// Kiểu dữ liệu khớp với các record trong backend/src/main/java/com/cowork/dto.

export type ResourceType = 'HOT_DESK' | 'FIXED_DESK' | 'FOCUS_BOOTH' | 'MEETING_ROOM' | 'EVENT_SPACE'
export type BookingStatus = 'HELD' | 'CONFIRMED' | 'FAILED' | 'EXPIRED' | 'CHECKED_IN' | 'OVERSTAY' | 'CHECKED_OUT' | 'COMPLETED' | 'CANCELLED' | 'NO_SHOW' | 'REFUND_PENDING' | 'REFUNDED'
export type StaffRole = 'ADMIN' | 'MANAGER' | 'RECEPTIONIST' | 'TECHNICIAN'
export type PaymentMethod = 'VIETQR' | 'E_WALLET' | 'CARD' | 'CASH' | 'POS'

export interface Branch { id: number; code: string; name: string; address: string; openTime: string; closeTime: string }
export interface Amenity { code: string; name: string }
export interface ResourceAmenity { code: string; name: string; quantity: number }
export interface Quote { blocks: number; blockMinutes: number; total: { amount: number } }
export interface AvailableResource {
  resourceId: number; code: string; name: string; type: ResourceType; capacity: number; zoneId: number; zoneName: string
  floor: number; posX: number | null; posY: number | null; amenities: ResourceAmenity[]; quote: Quote
}
export interface SlotSuggestion { startAt: string; endAt: string; freeCount: number; quote: Quote }
export interface Suggestions { nearbySlots: SlotSuggestion[]; otherTypes: AvailableResource[] }
export type SlotStatus = 'AVAILABLE' | 'HELD' | 'BOOKED' | 'MAINTENANCE'
export interface ResourceSlot { resourceId: number; code: string; name: string; type: ResourceType; capacity: number; posX: number | null; posY: number | null; status: SlotStatus; amenities: ResourceAmenity[] }
export interface ZonePlan { zoneId: number; name: string; floor: number; floorPlanUrl: string | null; resources: ResourceSlot[] }
export interface FloorPlan { branchId: number; branchName: string; zones: ZonePlan[] }
export interface Addon { id: number; branchId: number; code: string; name: string; stock: number; pricePerBlock: number; status: string }

export interface Charge { type: string; amount: number; startAt: string; endAt: string }
export interface PendingChange { resourceId: number; startAt: string; endAt: string; amountDue: number; expiresAt: string }
export interface Booking {
  id: number; code: string; qrToken: string; customerId: number; customerName: string; customerPhone: string; resourceId: number
  resourceCode: string; resourceName: string; resourceType: ResourceType; branchId: number | null; startAt: string; endAt: string
  partySize: number; status: BookingStatus; holdExpiresAt: string | null; totalAmount: number; paidAmount: number
  outstandingAmount: number; charges: Charge[]; addons: { addonId: number; code: string; name: string; quantity: number; unitPrice: number }[]
  checkedInAt: string | null; checkedOutAt: string | null; pendingChange: PendingChange | null; channel: 'ONLINE' | 'WALK_IN'
}
export interface BookingSummary {
  id: number; code: string; customerId: number; customerName: string; customerPhone: string; resourceId: number; resourceCode: string
  startAt: string; endAt: string; status: BookingStatus; totalAmount: number; paidAmount: number; createdAt: string; channel: string
}
export interface Page<T> { items: T[]; page: number; size: number; totalElements: number; totalPages: number }
export interface Payment {
  paymentId: number; bookingId: number | null; membershipPassId: number | null; amount: number; method: PaymentMethod
  status: 'INITIATED' | 'PENDING' | 'SUCCEEDED' | 'FAILED' | 'UNCONFIRMED'; gatewayTransactionId: string; checkoutUrl: string
}
export interface Invoice { invoiceNo: string; bookingCode: string; customerName: string; totalAmount: number; paidAmount: number; issuedAt: string; lines: { lineNo: number; description: string; amount: number }[] }
export interface MembershipPass { id: number; planName: string; remainingMinutes: number; purchasedAt: string; expiresAt: string; status: string; usable: boolean }
export interface Profile {
  type: 'CUSTOMER' | 'STAFF' | 'GUEST'; id: number; fullName: string; phone: string | null; email: string | null; phoneVerified: boolean
  role: StaffRole | null; branchId: number | null; notifyBeforeMinutes: number | null; preferredChannel: string | null
  membership: { remainingMinutes: number; passes: MembershipPass[] } | null
}
export interface AuthResponse { accessToken: string; expiresAt: string; user: Profile }
export interface MembershipPlan { id: number; name: string; totalMinutes: number; validDays: number; price: number; status: string; resourceTypes: ResourceType[] }
export interface MenuEntry { id: number; category: string; name: string; price: number; drink: boolean }
export interface ServiceOrder { id: number; bookingId: number; bookingCode: string; resourceCode: string; status: 'NEW' | 'PREPARING' | 'DELIVERED' | 'REJECTED'; note: string | null; rejectReason: string | null; total: number; createdAt: string; items: { name: string; quantity: number; unitPrice: number; freeDrink: boolean }[] }
export interface Ticket {
  id: number; bookingId: number | null; resourceId: number; resourceCode: string; category: string; priority: string; status: string
  description: string; resolution: string | null; assigneeId: number | null; assigneeName: string | null; createdAt: string; resolvedAt: string | null; attachments: string[]
}
export interface Compensation { id: number; bookingId: number; bookingCode: string; type: string; value: number; voucherCode: string | null; status: string; reason: string; createdBy: string; approvedBy: string | null; createdAt: string }
export type LiveStatus = 'FREE' | 'HELD' | 'RESERVED' | 'OCCUPIED' | 'ENDING_SOON' | 'OVERSTAY' | 'CLEANING' | 'MAINTENANCE'
export interface LiveBooking { id: number; code: string; customerName: string; maskedPhone: string; resourceId: number; resourceCode: string; startAt: string; endAt: string; status: BookingStatus; outstanding: number }
export interface LiveResource { id: number; code: string; name: string; type: ResourceType; capacity: number; zoneId: number; zoneName: string; floor: number; posX: number | null; posY: number | null; status: LiveStatus; booking: LiveBooking | null }
export interface Dashboard { resources: LiveResource[]; upcoming: LiveBooking[]; inUse: LiveBooking[]; endingSoon: LiveBooking[]; overstay: LiveBooking[]; awaitingPayment: LiveBooking[]; openOrders: number; openTickets: number }
export interface Refund { id: number; bookingId: number; bookingCode: string; amount: number; reason: string; status: string; method: PaymentMethod; attempts: number; lastError: string | null; requestedAt: string; completedAt: string | null }
export interface Customer { id: number; fullName: string; phone: string; email: string | null; hasAccount: boolean; notifyBeforeMinutes: number; preferredChannel: string }
