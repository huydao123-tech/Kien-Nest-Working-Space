package com.cowork.business.service;

import com.cowork.business.exception.DomainException;
import com.cowork.business.exception.NotFoundException;
import com.cowork.config.UploadProperties;
import com.cowork.dataaccess.entity.Booking;
import com.cowork.dataaccess.entity.Branch;
import com.cowork.dataaccess.entity.Customer;
import com.cowork.dataaccess.entity.SpaceResource;
import com.cowork.dataaccess.entity.Staff;
import com.cowork.dataaccess.entity.Ticket;
import com.cowork.dataaccess.entity.TicketAttachment;
import com.cowork.dataaccess.enums.StaffRole;
import com.cowork.dataaccess.enums.StaffStatus;
import com.cowork.dataaccess.enums.TicketCategory;
import com.cowork.dataaccess.enums.TicketPriority;
import com.cowork.dataaccess.enums.TicketStatus;
import com.cowork.dataaccess.integration.FileStorage;
import com.cowork.dataaccess.repository.SpaceResourceRepository;
import com.cowork.dataaccess.repository.StaffRepository;
import com.cowork.dataaccess.repository.TicketRepository;
import com.cowork.dto.Actor;
import com.cowork.dto.ServiceDtos.CreateTicketRequest;
import com.cowork.dto.ServiceDtos.TicketResponse;
import com.cowork.dto.ServiceDtos.UpdateTicketRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDateTime;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * UC11, UC17: báo sự cố và xử lý ticket.
 * Trạng thái: OPEN → IN_PROGRESS ⇄ ON_HOLD → RESOLVED → CLOSED; RESOLVED mở lại được thành IN_PROGRESS.
 * Sự cố mạng tự động ưu tiên HIGH (FR-SVC-03).
 */
@Service
@Transactional
public class TicketService {

    private static final Map<TicketStatus, Set<TicketStatus>> TRANSITIONS = Map.of(
            TicketStatus.OPEN, EnumSet.of(TicketStatus.IN_PROGRESS, TicketStatus.ON_HOLD, TicketStatus.RESOLVED, TicketStatus.CLOSED),
            TicketStatus.IN_PROGRESS, EnumSet.of(TicketStatus.ON_HOLD, TicketStatus.RESOLVED),
            TicketStatus.ON_HOLD, EnumSet.of(TicketStatus.IN_PROGRESS, TicketStatus.RESOLVED),
            TicketStatus.RESOLVED, EnumSet.of(TicketStatus.IN_PROGRESS, TicketStatus.CLOSED),
            TicketStatus.CLOSED, EnumSet.noneOf(TicketStatus.class));
    private static final Map<String, String> IMAGE_EXTENSIONS = Map.of(
            "image/jpeg", "jpg", "image/png", "png", "image/webp", "webp");

    private final TicketRepository tickets;
    private final BookingService bookingService;
    private final SpaceResourceRepository resources;
    private final StaffRepository staff;
    private final NotificationService notifications;
    private final FileStorage storage;
    private final UploadProperties uploads;
    private final Clock clock;

    public TicketService(TicketRepository tickets, BookingService bookingService, SpaceResourceRepository resources,
                         StaffRepository staff, NotificationService notifications, FileStorage storage, UploadProperties uploads,
                         Clock clock) {
        this.tickets = tickets;
        this.bookingService = bookingService;
        this.resources = resources;
        this.staff = staff;
        this.notifications = notifications;
        this.storage = storage;
        this.uploads = uploads;
        this.clock = clock;
    }

    /** FR-SVC-02: khách báo sự cố theo đơn của mình; nhân viên báo theo đơn hoặc theo vị trí. */
    public TicketResponse create(CreateTicketRequest request, Actor actor) {
        Booking booking = request.bookingId() == null ? null : bookingService.get(request.bookingId(), actor);
        SpaceResource resource;
        if (booking != null) {
            resource = booking.getResource();
        } else if (actor.isStaff() && request.resourceId() != null) {
            resource = resources.findById(request.resourceId()).orElseThrow(() -> new NotFoundException("Vị trí", request.resourceId()));
            BranchAccess.require(actor, resource);
        } else {
            throw new DomainException("TICKET_TARGET_REQUIRED", "Hãy chọn đơn (hoặc vị trí, với nhân viên) gặp sự cố");
        }
        Customer reporter = actor.isStaff() || booking == null ? null : booking.getCustomer();
        TicketPriority priority = request.category() == TicketCategory.NETWORK ? TicketPriority.HIGH : TicketPriority.NORMAL;
        Ticket ticket = new Ticket(resource, booking, reporter, request.category(), priority, request.description().trim());
        ticket.setCreatedAt(now());
        Ticket saved = tickets.save(ticket);
        Branch branch = BranchAccess.branchOf(resource);
        if (branch != null) {
            notifications.alertStaff(branch.getId(), List.of(StaffRole.TECHNICIAN, StaffRole.RECEPTIONIST), booking,
                    "Sự cố mới (" + priority + ") tại " + resource.getCode() + ": " + saved.getDescription());
        }
        return TicketResponse.from(saved);
    }

    /** Ảnh đính kèm: chỉ người thấy được ticket mới thêm được. Kiểu ảnh xét theo nội dung file, không tin đuôi file. */
    public TicketResponse attach(Long ticketId, byte[] content, Actor actor) {
        Ticket ticket = visible(ticketId, actor);
        if (ticket.getAttachments().size() >= uploads.maxFilesPerTicket()) {
            throw new DomainException("TOO_MANY_FILES", "Mỗi ticket tối đa " + uploads.maxFilesPerTicket() + " ảnh");
        }
        String extension = IMAGE_EXTENSIONS.get(sniff(content));
        if (extension == null) {
            throw new DomainException("INVALID_IMAGE", "Chỉ nhận ảnh JPG, PNG hoặc WEBP");
        }
        TicketAttachment attachment = new TicketAttachment(ticket, storage.store(content, extension));
        attachment.setUploadedAt(now());
        ticket.getAttachments().add(attachment);
        return TicketResponse.from(tickets.save(ticket));
    }

    @Transactional(readOnly = true)
    public TicketResponse get(Long ticketId, Actor actor) {
        return TicketResponse.from(visible(ticketId, actor));
    }

    /** FR-SVC-03: khách theo dõi ticket của mình (khách vãng lai: ticket của đơn đã tra cứu). */
    @Transactional(readOnly = true)
    public List<TicketResponse> listMine(Actor actor) {
        List<Ticket> mine = actor.isCustomer() ? tickets.findByReporter(actor.id()) : tickets.findByBooking(actor.bookingId());
        return mine.stream().map(TicketResponse::from).toList();
    }

    /** Ticket của chi nhánh cho nhân viên. {@code openOnly}: chưa đóng. Ưu tiên cao trước, cũ trước. */
    @Transactional(readOnly = true)
    public List<TicketResponse> list(Long branchId, boolean openOnly, Actor actor) {
        BranchAccess.require(actor, branchId);
        Set<TicketStatus> statuses = openOnly
                ? EnumSet.of(TicketStatus.OPEN, TicketStatus.IN_PROGRESS, TicketStatus.ON_HOLD)
                : EnumSet.allOf(TicketStatus.class);
        return tickets.findInBranch(branchId, statuses).stream()
                .sorted((a, b) -> b.getPriority().compareTo(a.getPriority()))
                .map(TicketResponse::from).toList();
    }

    public TicketResponse assign(Long ticketId, Long staffId, Actor actor) {
        Ticket ticket = lockFor(ticketId, actor);
        Staff assignee = staff.findById(staffId).filter(s -> s.getStatus() == StaffStatus.ACTIVE)
                .orElseThrow(() -> new NotFoundException("Nhân viên", staffId));
        if (ticket.getStatus() == TicketStatus.CLOSED) {
            throw new DomainException("INVALID_TICKET_STATE", "Ticket đã đóng");
        }
        ticket.setAssignee(assignee);
        if (ticket.getStatus() == TicketStatus.OPEN) {
            ticket.setStatus(TicketStatus.IN_PROGRESS);
            notifyReporter(ticket);
        }
        return TicketResponse.from(ticket);
    }

    public TicketResponse update(Long ticketId, UpdateTicketRequest request, Actor actor) {
        Ticket ticket = lockFor(ticketId, actor);
        if (request.priority() != null) {
            ticket.setPriority(request.priority());
        }
        if (request.resolution() != null && !request.resolution().isBlank()) {
            ticket.setResolution(request.resolution().trim());
        }
        if (request.status() != null && request.status() != ticket.getStatus()) {
            changeStatus(ticket, request.status());
        }
        return TicketResponse.from(ticket);
    }

    private void changeStatus(Ticket ticket, TicketStatus next) {
        if (!TRANSITIONS.get(ticket.getStatus()).contains(next)) {
            throw new DomainException("INVALID_TICKET_STATE", "Không chuyển được từ " + ticket.getStatus() + " sang " + next);
        }
        if (next == TicketStatus.RESOLVED && ticket.getResolution() == null) {
            throw new DomainException("RESOLUTION_REQUIRED", "Hãy ghi cách đã xử lý");
        }
        ticket.setStatus(next);
        if (next == TicketStatus.RESOLVED) {
            ticket.setResolvedAt(now());
        } else if (next == TicketStatus.IN_PROGRESS) {
            ticket.setResolvedAt(null);
        }
        notifyReporter(ticket);
    }

    private void notifyReporter(Ticket ticket) {
        String message = "Sự cố tại " + ticket.getResource().getCode() + ": " + switch (ticket.getStatus()) {
            case OPEN -> "đã tiếp nhận.";
            case IN_PROGRESS -> "đang được xử lý.";
            case ON_HOLD -> "đang chờ linh kiện / bên thứ ba.";
            case RESOLVED -> "đã khắc phục. " + ticket.getResolution();
            case CLOSED -> "đã đóng.";
        };
        notifications.ticketUpdated(ticket.getReportedBy(), ticket.getBooking(), message);
    }

    private Ticket visible(Long ticketId, Actor actor) {
        Ticket ticket = tickets.findById(ticketId).orElseThrow(() -> new NotFoundException("Ticket", ticketId));
        if (actor.isStaff()) {
            BranchAccess.require(actor, ticket.getResource());
            return ticket;
        }
        boolean reporter = actor.isCustomer() && ticket.getReportedBy() != null && ticket.getReportedBy().getId().equals(actor.id());
        boolean guest = ticket.getBooking() != null && ticket.getBooking().getId().equals(actor.bookingId());
        if (!reporter && !guest) {
            throw new NotFoundException("Ticket", ticketId);
        }
        return ticket;
    }

    private Ticket lockFor(Long ticketId, Actor actor) {
        Ticket ticket = tickets.findByIdForUpdate(ticketId).orElseThrow(() -> new NotFoundException("Ticket", ticketId));
        BranchAccess.require(actor, ticket.getResource());
        return ticket;
    }

    /** Nhận dạng ảnh theo các byte đầu file. Không phải ảnh được hỗ trợ → rỗng. */
    private static String sniff(byte[] c) {
        if (c.length > 3 && (c[0] & 0xFF) == 0xFF && (c[1] & 0xFF) == 0xD8 && (c[2] & 0xFF) == 0xFF) {
            return "image/jpeg";
        }
        if (c.length > 8 && (c[0] & 0xFF) == 0x89 && c[1] == 'P' && c[2] == 'N' && c[3] == 'G') {
            return "image/png";
        }
        if (c.length > 12 && c[0] == 'R' && c[1] == 'I' && c[2] == 'F' && c[3] == 'F' && c[8] == 'W' && c[9] == 'E' && c[10] == 'B' && c[11] == 'P') {
            return "image/webp";
        }
        return "";
    }

    private LocalDateTime now() {
        return LocalDateTime.now(clock);
    }
}
