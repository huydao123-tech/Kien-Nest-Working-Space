import { CHARGE_LABEL, DEDUCTIONS, money, time } from '../../lib/format'
import type { Booking } from '../../lib/types'

/** FR-BOOK-06: từng khoản tiền của đơn. */
export function ChargeTable({ booking }: { booking: Booking }) {
  return (
    <table>
      <tbody>
        {booking.charges.map((c, i) => (
          <tr key={i}>
            <td>{CHARGE_LABEL[c.type] ?? c.type}{c.type !== 'SERVICE' && <span className="muted small"> {time(c.startAt)}–{time(c.endAt)}</span>}</td>
            <td className="num">{DEDUCTIONS.includes(c.type) ? `−${money(c.amount)}` : money(c.amount)}</td>
          </tr>
        ))}
        <tr className="total-row"><td>Tổng cộng</td><td className="num">{money(booking.totalAmount)}</td></tr>
        <tr><td>Đã trả</td><td className="num">{money(booking.paidAmount)}</td></tr>
        {booking.outstandingAmount > 0 && <tr><td className="strong">Còn phải trả</td><td className="num strong">{money(booking.outstandingAmount)}</td></tr>}
      </tbody>
    </table>
  )
}
