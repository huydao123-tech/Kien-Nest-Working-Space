// Định dạng hiển thị: tiền VND, ngày dd/MM/yyyy, giờ 24h (NFR-13). API dùng giờ Việt Nam dạng "2026-11-02T09:00:00" không kèm múi giờ.

import type { BookingStatus, LiveStatus, ResourceType, SlotStatus } from './types'

export const money = (amount: number) => `${amount.toLocaleString('vi-VN')}đ`

const pad = (n: number) => String(n).padStart(2, '0')

export const toIso = (d: Date) => `${d.getFullYear()}-${pad(d.getMonth() + 1)}-${pad(d.getDate())}T${pad(d.getHours())}:${pad(d.getMinutes())}:00`
export const isoDate = (d: Date) => toIso(d).slice(0, 10)
export const addMinutes = (iso: string, minutes: number) => toIso(new Date(new Date(iso).getTime() + minutes * 60_000))
export const minutesBetween = (a: string, b: string) => Math.round((new Date(b).getTime() - new Date(a).getTime()) / 60_000)

export const time = (iso: string) => iso.slice(11, 16)
export const date = (iso: string) => `${iso.slice(8, 10)}/${iso.slice(5, 7)}/${iso.slice(0, 4)}`
export const dateTime = (iso: string) => `${time(iso)} ${date(iso)}`
export const range = (start: string, end: string) => `${time(start)}–${time(end)}, ${date(start)}`

export const duration = (minutes: number) => {
  const h = Math.floor(minutes / 60)
  const m = minutes % 60
  return [h ? `${h} giờ` : '', m ? `${m} phút` : ''].filter(Boolean).join(' ') || '0 phút'
}

export const TYPE_LABEL: Record<ResourceType, string> = {
  HOT_DESK: 'Chỗ ngồi linh hoạt', FIXED_DESK: 'Bàn cố định', FOCUS_BOOTH: 'Pod cá nhân', MEETING_ROOM: 'Phòng họp', EVENT_SPACE: 'Không gian sự kiện',
}
export const RESOURCE_TYPES = Object.keys(TYPE_LABEL) as ResourceType[]

export const STATUS_LABEL: Record<BookingStatus, string> = {
  HELD: 'Chờ thanh toán', CONFIRMED: 'Đã đặt', FAILED: 'Thanh toán lỗi', EXPIRED: 'Hết hạn giữ chỗ', CHECKED_IN: 'Đang sử dụng', OVERSTAY: 'Quá giờ',
  CHECKED_OUT: 'Chờ thu tiền', COMPLETED: 'Hoàn tất', CANCELLED: 'Đã hủy', NO_SHOW: 'Không đến', REFUND_PENDING: 'Chờ hoàn tiền', REFUNDED: 'Đã hoàn tiền',
}
export const SLOT_LABEL: Record<SlotStatus, string> = { AVAILABLE: 'Trống', HELD: 'Đang giữ', BOOKED: 'Đã đặt', MAINTENANCE: 'Bảo trì' }
export const LIVE_LABEL: Record<LiveStatus, string> = {
  FREE: 'Trống', HELD: 'Đang giữ', RESERVED: 'Sắp có khách', OCCUPIED: 'Đang dùng', ENDING_SOON: 'Sắp hết giờ', OVERSTAY: 'Quá giờ', CLEANING: 'Cần dọn', MAINTENANCE: 'Bảo trì',
}
export const CHARGE_LABEL: Record<string, string> = {
  RENTAL: 'Tiền thuê', ADDON: 'Thiết bị thuê kèm', EXTENSION: 'Gia hạn', OVERSTAY_SURCHARGE: 'Phụ phí quá giờ', SERVICE: 'Dịch vụ tại chỗ',
  SWAP_DIFFERENCE: 'Chênh lệch đổi chỗ', VOUCHER_DISCOUNT: 'Giảm giá voucher', MEMBERSHIP_DEDUCTION: 'Trừ giờ gói thành viên',
}
export const DEDUCTIONS = ['VOUCHER_DISCOUNT', 'MEMBERSHIP_DEDUCTION']
export const ORDER_LABEL: Record<string, string> = { NEW: 'Chờ nhận', PREPARING: 'Đang làm', DELIVERED: 'Đã giao', REJECTED: 'Từ chối' }
export const TICKET_LABEL: Record<string, string> = { OPEN: 'Mới', IN_PROGRESS: 'Đang xử lý', ON_HOLD: 'Tạm chờ', RESOLVED: 'Đã khắc phục', CLOSED: 'Đã đóng' }
export const CATEGORY_LABEL: Record<string, string> = { NETWORK: 'Mạng', POWER: 'Điện / ổ cắm', AIR_CON: 'Điều hòa', CLEANING: 'Vệ sinh', OTHER: 'Khác' }
export const PRIORITY_LABEL: Record<string, string> = { LOW: 'Thấp', NORMAL: 'Thường', HIGH: 'Cao' }
export const METHOD_LABEL: Record<string, string> = { VIETQR: 'VietQR', E_WALLET: 'Ví điện tử', CARD: 'Thẻ', CASH: 'Tiền mặt', POS: 'Máy POS' }
export const ROLE_LABEL: Record<string, string> = { ADMIN: 'Quản trị', MANAGER: 'Quản lý', RECEPTIONIST: 'Lễ tân', TECHNICIAN: 'Kỹ thuật' }
export const COMP_LABEL: Record<string, string> = { FREE_DRINK: 'Đồ uống miễn phí', VOUCHER: 'Voucher', FREE_MINUTES: 'Phút miễn phí', REFUND: 'Hoàn tiền' }
export const COMP_STATUS: Record<string, string> = { PENDING: 'Chờ duyệt', APPROVED: 'Đã duyệt', REJECTED: 'Từ chối' }
export const REFUND_STATUS: Record<string, string> = { REQUESTED: 'Chờ hoàn', PROCESSING: 'Đang hoàn', REFUNDED: 'Đã hoàn', FAILED: 'Lỗi', CANCELLED: 'Đã hủy' }
export const REFUND_REASON: Record<string, string> = { CUSTOMER_CANCELLED: 'Khách hủy đơn', RESCHEDULE_PRICE_DIFF: 'Đổi sang chỗ rẻ hơn', LATE_PAYMENT: 'Tiền về trễ', LATE_PAYMENT_FINAL: 'Tiền về trễ', UNEXPECTED_PAYMENT: 'Tiền không khớp khoản nào', COMPENSATION: 'Đền bù' }
export const PASS_STATUS: Record<string, string> = { PENDING_PAYMENT: 'Chờ thanh toán', ACTIVE: 'Đang dùng', EXPIRED: 'Hết hạn', USED_UP: 'Đã hết giờ', CANCELLED: 'Đã hủy' }
export const CHANNEL_LABEL: Record<string, string> = { SMS: 'SMS', ZALO: 'Zalo', EMAIL: 'Email', PUSH: 'Thông báo đẩy' }
