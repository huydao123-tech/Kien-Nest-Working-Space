import { useState } from 'react'
import { Link, useNavigate, useParams } from 'react-router-dom'
import { api, ApiError } from '../../lib/api'
import { bookingAuth } from '../../lib/auth'
import { money, range, METHOD_LABEL } from '../../lib/format'
import type { Booking, Payment, PaymentMethod } from '../../lib/types'
import { Button, clock, Loading, Qr, useAction, useCountdown, useLoad } from '../../lib/ui'
import { ChargeTable } from './ChargeTable'

const ONLINE: PaymentMethod[] = ['VIETQR', 'E_WALLET', 'CARD']

/** Chọn cách trả và trang cổng thanh toán giả lập; dùng cho đơn và cho gói thành viên. */
export function PaymentBox({ amount, start, onPaid }: { amount: number | null; start: (method: PaymentMethod) => Promise<Payment>; onPaid: () => void }) {
  const [method, setMethod] = useState<PaymentMethod>('VIETQR')
  const [payment, setPayment] = useState<Payment | null>(null)
  const { busy, run } = useAction()

  const open = () => run(async () => setPayment(await start(method)))
  const finish = (result: 'SUCCESS' | 'FAILED', webhook = true) => run(async () => {
    const query = new URLSearchParams({ result, amount: String(payment!.amount), webhook: String(webhook) })
    await api.post(`/api/payments/sandbox/${payment!.gatewayTransactionId}/complete?${query}`)
    if (webhook) onPaid()
  }, webhook ? undefined : 'Cổng đã ghi nhận nhưng không báo về. Hệ thống sẽ tự đối soát sau khoảng 2–3 phút.')

  if (!payment) {
    return (
      <div className="stack">
        <div className="chips" role="radiogroup" aria-label="Cách thanh toán">
          {ONLINE.map((m) => <button key={m} type="button" role="radio" aria-checked={m === method} className={`chip ${m === method ? 'on' : ''}`} onClick={() => setMethod(m)}>{METHOD_LABEL[m]}</button>)}
        </div>
        <Button onClick={open} busy={busy}>Thanh toán{amount !== null && ` ${money(amount)}`}</Button>
      </div>
    )
  }
  return (
    <div className="stack">
      <p className="note">Cổng thanh toán giả lập (môi trường thử). Không có tiền thật được chuyển.</p>
      <div className="row" style={{ alignItems: 'flex-start' }}>
        <Qr text={`${payment.gatewayTransactionId}|${payment.amount}`} size={160} />
        <dl className="dl">
          <dt>Số tiền</dt><dd>{money(payment.amount)}</dd>
          <dt>Cách trả</dt><dd>{METHOD_LABEL[payment.method]}</dd>
          <dt>Mã giao dịch</dt><dd className="small">{payment.gatewayTransactionId}</dd>
        </dl>
      </div>
      <div className="row">
        <Button onClick={() => finish('SUCCESS')} busy={busy}>Giả lập trả thành công</Button>
        <Button kind="ghost" onClick={() => finish('FAILED')} busy={busy}>Giả lập trả lỗi</Button>
        <Button kind="ghost" onClick={() => finish('SUCCESS', false)} busy={busy}>Trả xong nhưng mất webhook</Button>
      </div>
    </div>
  )
}

export function PayPage() {
  const id = Number(useParams().bookingId)
  const navigate = useNavigate()
  const { data: booking, error, reload } = useLoad(() => api.get<Booking>(`/api/bookings/${id}`, undefined, bookingAuth(id)), [id])
  const deadline = booking?.status === 'HELD' ? booking.holdExpiresAt : booking?.pendingChange?.expiresAt ?? null
  const left = useCountdown(deadline)

  if (!booking) return <div className="page"><Loading error={error} retry={reload} /></div>
  const amount = booking.pendingChange?.amountDue ?? booking.outstandingAmount
  const payable = amount > 0 && ['HELD', 'CONFIRMED', 'CHECKED_IN', 'OVERSTAY', 'CHECKED_OUT'].includes(booking.status)
  const expired = deadline !== null && left === 0

  return (
    <div className="page stack">
      <h1>Thanh toán đơn {booking.code}</h1>
      <div className="two">
        <div className="card stack">
          {!payable ? (
            <p>Đơn này không còn khoản cần thanh toán. <Link to={`/don/${id}`}>Xem đơn</Link></p>
          ) : expired ? (
            <p className="note">Đã hết thời gian giữ chỗ. <Link to="/">Tìm chỗ khác</Link></p>
          ) : (
            <>
              {deadline && <div><div className="muted">Chỗ được giữ cho bạn trong</div><div className={`timer ${left < 60 ? 'low' : ''}`}>{clock(left)}</div></div>}
              <PaymentBox
                amount={amount}
                start={(method) => api.post<Payment>(`/api/bookings/${id}/payments`, { method }).catch((e) => {
                  if (e instanceof ApiError && e.code === 'BOOKING_NOT_PAYABLE') reload()
                  throw e
                })}
                onPaid={() => navigate(`/don/${id}`)}
              />
            </>
          )}
        </div>
        <div className="card stack">
          <div><div className="strong">{booking.resourceName} ({booking.resourceCode})</div><div className="muted">{range(booking.startAt, booking.endAt)}</div></div>
          <ChargeTable booking={booking} />
        </div>
      </div>
    </div>
  )
}
