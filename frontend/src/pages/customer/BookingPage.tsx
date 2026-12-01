import { useState } from 'react'
import { Link, useNavigate, useParams } from 'react-router-dom'
import { api, ApiError } from '../../lib/api'
import { bookingAuth } from '../../lib/auth'
import { addMinutes, CATEGORY_LABEL, dateTime, duration, isoDate, minutesBetween, money, ORDER_LABEL, range, time, TICKET_LABEL, TYPE_LABEL } from '../../lib/format'
import type { AvailableResource, Booking, Branch, Invoice, MenuEntry, ServiceOrder, Ticket } from '../../lib/types'
import { Badge, Button, clock, Empty, errorText, Field, Loading, Modal, Qr, useAction, useCountdown, useLoad } from '../../lib/ui'
import { ChargeTable } from './ChargeTable'
import { timeSlots } from './SearchPage'

type Dialog = 'extend' | 'reschedule' | 'cancel' | 'order' | 'ticket' | 'invoice' | 'relocate' | null

/** Chi tiết đơn của khách: QR, đồng hồ, gia hạn, gọi món, báo sự cố, đổi, hủy (SRS 6.1 "Booking hiện tại"). */
export function BookingPage() {
  const id = Number(useParams().id)
  const navigate = useNavigate()
  const auth = bookingAuth(id)
  const { data: booking, error, reload } = useLoad(() => api.get<Booking>(`/api/bookings/${id}`, undefined, auth), [id])
  const [dialog, setDialog] = useState<Dialog>(null)
  const inUse = booking?.status === 'CHECKED_IN' || booking?.status === 'OVERSTAY'
  const left = useCountdown(inUse ? booking!.endAt : null)

  if (!booking) return <div className="page"><Loading error={error} retry={reload} /></div>
  const close = () => setDialog(null)
  const done = () => { close(); reload() }
  const confirmed = booking.status === 'CONFIRMED'
  const changeable = confirmed && minutesBetween(new Date().toISOString(), booking.startAt) >= 120

  return (
    <div className="page stack">
      <div className="row between">
        <div className="row"><h1>Đơn {booking.code}</h1><Badge value={booking.status} /></div>
        <div className="row">
          {booking.status === 'HELD' && <Button onClick={() => navigate(`/thanh-toan/${id}`)}>Thanh toán {money(booking.outstandingAmount)}</Button>}
          {booking.status !== 'HELD' && (booking.pendingChange || booking.outstandingAmount > 0) && ['CONFIRMED', 'CHECKED_IN', 'OVERSTAY', 'CHECKED_OUT'].includes(booking.status) && (
            <Button onClick={() => navigate(`/thanh-toan/${id}`)}>Trả {money(booking.pendingChange?.amountDue ?? booking.outstandingAmount)}</Button>
          )}
        </div>
      </div>

      {booking.pendingChange && <p className="note">Bạn đang đổi sang {range(booking.pendingChange.startAt, booking.pendingChange.endAt)}. Trả thêm {money(booking.pendingChange.amountDue)} trước {time(booking.pendingChange.expiresAt)} để hoàn tất, quá giờ đơn giữ nguyên chỗ cũ.</p>}
      {booking.status === 'REFUND_PENDING' && (
        <div className="note row between">
          <span>Tiền của bạn về sau khi chỗ đã có người đặt. Chọn chỗ tương đương, hoặc chờ hoàn tiền 100%.</span>
          <Button onClick={() => setDialog('relocate')}>Chọn chỗ khác</Button>
        </div>
      )}

      <div className="two">
        <div className="stack">
          <div className="card stack">
            <dl className="dl">
              <dt>Chỗ</dt><dd>{booking.resourceName} ({booking.resourceCode}), {TYPE_LABEL[booking.resourceType]}</dd>
              <dt>Thời gian</dt><dd>{range(booking.startAt, booking.endAt)} ({duration(minutesBetween(booking.startAt, booking.endAt))})</dd>
              <dt>Số người</dt><dd>{booking.partySize}</dd>
              {booking.addons.length > 0 && <><dt>Thuê kèm</dt><dd>{booking.addons.map((a) => `${a.name} ×${a.quantity}`).join(', ')}</dd></>}
              {booking.checkedInAt && <><dt>Giờ vào</dt><dd>{dateTime(booking.checkedInAt)}</dd></>}
              {booking.checkedOutAt && <><dt>Giờ ra</dt><dd>{dateTime(booking.checkedOutAt)}</dd></>}
            </dl>
            {inUse && <div><div className="muted">{left > 0 ? 'Thời gian còn lại' : 'Đã hết giờ, hãy gia hạn hoặc check-out'}</div><div className={`timer ${left < 900 ? 'low' : ''}`}>{left >= 3600 ? `${Math.floor(left / 3600)}:${clock(left % 3600).padStart(5, '0')}` : clock(left)}</div></div>}
            {inUse && <Wifi id={id} />}
            <div className="row">
              {inUse && <Button onClick={() => setDialog('extend')}>Gia hạn</Button>}
              {inUse && <Button kind="soft" onClick={() => setDialog('order')}>Gọi món</Button>}
              {(inUse || confirmed) && <Button kind="soft" onClick={() => setDialog('ticket')}>Báo sự cố</Button>}
              {changeable && <Button kind="ghost" onClick={() => setDialog('reschedule')}>Đổi chỗ / giờ</Button>}
              {changeable && <Button kind="danger" onClick={() => setDialog('cancel')}>Hủy đơn</Button>}
              {!['HELD', 'FAILED', 'EXPIRED', 'CANCELLED', 'REFUND_PENDING', 'REFUNDED'].includes(booking.status) && <Button kind="ghost" onClick={() => setDialog('invoice')}>Biên lai</Button>}
            </div>
            {confirmed && !changeable && <p className="small muted">Chỉ đổi hoặc hủy được khi còn ít nhất 2 giờ trước giờ bắt đầu.</p>}
          </div>
          <div className="card"><h2 style={{ marginBottom: 8 }}>Tiền của đơn</h2><ChargeTable booking={booking} /></div>
          {(inUse || ['CHECKED_OUT', 'COMPLETED'].includes(booking.status)) && <Orders id={id} version={booking.outstandingAmount} />}
          <Tickets bookingId={id} version={dialog} />
        </div>
        {(confirmed || inUse) && (
          <div className="card stack" style={{ alignItems: 'center', textAlign: 'center' }}>
            <h2>{confirmed ? 'Mã check-in' : 'Mã check-out'}</h2>
            <Qr text={booking.qrToken} size={230} />
            <p className="small muted">Đưa mã này vào máy quét ở cửa hoặc quầy. {confirmed && 'Được vào sớm tối đa 15 phút.'}</p>
          </div>
        )}
      </div>

      {dialog === 'extend' && <ExtendDialog booking={booking} onClose={close} onDone={done} />}
      {dialog === 'reschedule' && <RescheduleDialog booking={booking} onClose={close} onDone={done} />}
      {dialog === 'cancel' && <CancelDialog booking={booking} onClose={close} onDone={done} />}
      {dialog === 'order' && <OrderDialog bookingId={id} branchId={booking.branchId!} onClose={close} onDone={done} />}
      {dialog === 'ticket' && <TicketDialog bookingId={id} onClose={close} onDone={done} />}
      {dialog === 'invoice' && <InvoiceDialog bookingId={id} onClose={close} />}
      {dialog === 'relocate' && <RelocateDialog booking={booking} onClose={close} onDone={done} />}
      <Link to="/">Đặt chỗ khác</Link>
    </div>
  )
}

function Wifi({ id }: { id: number }) {
  const { data } = useLoad(() => api.get<{ username: string; password: string } | null>(`/api/bookings/${id}/wifi`, undefined, bookingAuth(id)), [id])
  if (!data) return null
  return <p className="note note-info">Wi-Fi: tài khoản <b>{data.username}</b>, mật khẩu <b>{data.password}</b></p>
}

function Orders({ id, version }: { id: number; version: unknown }) {
  const { data } = useLoad(() => api.get<ServiceOrder[]>(`/api/bookings/${id}/service-orders`, undefined, bookingAuth(id)), [id, version])
  if (!data || data.length === 0) return null
  return (
    <div className="card">
      <h2 style={{ marginBottom: 8 }}>Món đã gọi</h2>
      <table><tbody>
        {data.map((o) => (
          <tr key={o.id}>
            <td>{o.items.map((i) => `${i.quantity} ${i.name}${i.freeDrink ? ' (miễn phí)' : ''}`).join(', ')}{o.rejectReason && <div className="small muted">{o.rejectReason}</div>}</td>
            <td><Badge value={o.status} label={ORDER_LABEL[o.status]} /></td>
            <td className="num">{money(o.total)}</td>
          </tr>
        ))}
      </tbody></table>
    </div>
  )
}

function Tickets({ bookingId, version }: { bookingId: number; version: unknown }) {
  const { data } = useLoad(() => api.get<Ticket[]>('/api/me/tickets', undefined, bookingAuth(bookingId)), [bookingId, version])
  const mine = data?.filter((t) => t.bookingId === bookingId) ?? []
  if (mine.length === 0) return null
  return (
    <div className="card">
      <h2 style={{ marginBottom: 8 }}>Sự cố đã báo</h2>
      <table><tbody>
        {mine.map((t) => (
          <tr key={t.id}>
            <td>{CATEGORY_LABEL[t.category]}: {t.description}{t.resolution && <div className="small muted">Đã xử lý: {t.resolution}</div>}</td>
            <td className="num"><Badge value={t.status} label={TICKET_LABEL[t.status]} /></td>
          </tr>
        ))}
      </tbody></table>
    </div>
  )
}

interface DialogProps { booking: Booking; onClose: () => void; onDone: () => void }

function ExtendDialog({ booking, onClose, onDone }: DialogProps) {
  const auth = bookingAuth(booking.id)
  const [minutes, setMinutes] = useState(30)
  const newEndAt = addMinutes(booking.endAt, minutes)
  const { data: quote, error } = useLoad(() => api.get<{ amount: number; available: boolean }>(`/api/bookings/${booking.id}/extension-quote`, { newEndAt }, auth), [newEndAt])
  const { data: others } = useLoad(() => api.get<AvailableResource[]>(`/api/bookings/${booking.id}/alternatives`, { untilAt: newEndAt }, auth), [newEndAt])
  const { busy, run } = useAction()
  const submit = async () => { if (await run(() => api.post(`/api/bookings/${booking.id}/extend`, { newEndAt }, auth), 'Đã gia hạn')) onDone() }
  return (
    <Modal title="Gia hạn" onClose={onClose}>
      <div className="stack">
        <div className="chips">{[30, 60, 90, 120].map((m) => <button key={m} type="button" className={`chip ${m === minutes ? 'on' : ''}`} onClick={() => setMinutes(m)}>+{duration(m)}</button>)}</div>
        <p>Giờ kết thúc mới: <b>{time(newEndAt)}</b></p>
        {error ? <p className="note">{error}</p> : !quote ? <Loading /> : quote.available ? (
          <>
            <p>Phí gia hạn: <b>{money(quote.amount)}</b></p>
            <Button onClick={submit} busy={busy}>Gia hạn</Button>
          </>
        ) : (
          <div className="stack-sm">
            <p className="note">Chỗ này đã có khách đặt tiếp nên không gia hạn được.</p>
            {others && others.length > 0
              ? <p>Chỗ tương đương còn trống tới {time(newEndAt)}: <b>{others.map((r) => r.code).join(', ')}</b>. Báo lễ tân để chuyển chỗ.</p>
              : <p>Hiện không còn chỗ tương đương.</p>}
          </div>
        )}
      </div>
    </Modal>
  )
}

function RescheduleDialog({ booking, onClose, onDone }: DialogProps) {
  const auth = bookingAuth(booking.id)
  const navigate = useNavigate()
  const { data: branches } = useLoad(() => api.get<Branch[]>('/api/branches'), [])
  const branch = branches?.find((b) => b.id === booking.branchId)
  const [day, setDay] = useState(booking.startAt.slice(0, 10))
  const [at, setAt] = useState(time(booking.startAt))
  const [minutes, setMinutes] = useState(minutesBetween(booking.startAt, booking.endAt))
  const [resourceId, setResourceId] = useState<number | null>(null)
  const startAt = `${day}T${at}:00`
  const endAt = addMinutes(startAt, minutes)
  const { data: free } = useLoad(() => api.get<AvailableResource[]>('/api/availability', { branchId: booking.branchId, type: booking.resourceType, startAt, endAt, partySize: booking.partySize }).catch(() => []), [startAt, endAt])
  const { busy, run } = useAction()
  const submit = async () => {
    let pay = false
    const ok = await run(async () => {
      const result = await api.post<{ paymentRequired: boolean }>(`/api/bookings/${booking.id}/reschedule`, { resourceId, startAt, endAt }, auth)
      pay = result.paymentRequired
    })
    if (ok) { if (pay) navigate(`/thanh-toan/${booking.id}`); else onDone() }
  }
  return (
    <Modal title="Đổi chỗ hoặc giờ" onClose={onClose}>
      <form className="stack" onSubmit={(e) => { e.preventDefault(); void submit() }}>
        <Field label="Ngày"><input type="date" min={isoDate(new Date())} value={day} onChange={(e) => setDay(e.target.value)} required /></Field>
        <div className="grid-form">
          <Field label="Bắt đầu"><select value={at} onChange={(e) => setAt(e.target.value)}>{(branch ? timeSlots(branch.openTime, branch.closeTime) : [at]).map((s) => <option key={s}>{s}</option>)}</select></Field>
          <Field label="Thời lượng"><select value={minutes} onChange={(e) => setMinutes(Number(e.target.value))}>{[60, 90, 120, 150, 180, 240, 300, 360, 480].map((m) => <option key={m} value={m}>{duration(m)}</option>)}</select></Field>
        </div>
        <Field label="Chỗ" hint={free && free.length === 0 ? 'Không còn chỗ trống khác trong khung giờ này' : undefined}>
          <select value={resourceId ?? ''} onChange={(e) => setResourceId(e.target.value ? Number(e.target.value) : null)}>
            <option value="">Giữ chỗ hiện tại ({booking.resourceCode})</option>
            {free?.map((r) => <option key={r.resourceId} value={r.resourceId}>{r.code}, {r.name}, {money(r.quote.total.amount)}</option>)}
          </select>
        </Field>
        <p className="small muted">Chỗ mới rẻ hơn thì hoàn phần chênh, đắt hơn thì trả thêm trong 10 phút.</p>
        <Button type="submit" busy={busy}>Đổi</Button>
      </form>
    </Modal>
  )
}

function CancelDialog({ booking, onClose, onDone }: DialogProps) {
  const { busy, run } = useAction()
  const submit = async () => { if (await run(() => api.post(`/api/bookings/${booking.id}/cancel`, undefined, bookingAuth(booking.id)), 'Đã hủy đơn, tiền sẽ được hoàn')) onDone() }
  return (
    <Modal title="Hủy đơn" onClose={onClose}>
      <div className="stack">
        <p>Bạn được hoàn 100%: <b>{money(booking.paidAmount)}</b>. Đơn đã hủy không khôi phục được.</p>
        <div className="row"><Button kind="danger" onClick={submit} busy={busy}>Hủy đơn</Button><Button kind="ghost" onClick={onClose}>Giữ đơn</Button></div>
      </div>
    </Modal>
  )
}

function RelocateDialog({ booking, onClose, onDone }: DialogProps) {
  const auth = bookingAuth(booking.id)
  const { data, error } = useLoad(() => api.get<AvailableResource[]>(`/api/bookings/${booking.id}/alternatives`, undefined, auth), [booking.id])
  const { busy, run } = useAction()
  const pick = async (resourceId: number) => { if (await run(() => api.post(`/api/bookings/${booking.id}/relocate`, { resourceId }, auth), 'Đã xác nhận chỗ mới')) onDone() }
  return (
    <Modal title="Chọn chỗ tương đương" onClose={onClose}>
      {!data ? <Loading error={error} /> : data.length === 0 ? <Empty>Không còn chỗ tương đương. Tiền sẽ được hoàn lại.</Empty> : (
        <div className="stack-sm">{data.map((r) => <div key={r.resourceId} className="row between"><span>{r.name} ({r.code})</span><Button className="btn-sm" busy={busy} onClick={() => pick(r.resourceId)}>Chọn</Button></div>)}</div>
      )}
    </Modal>
  )
}

/** Gọi món; lễ tân dùng chung để gọi hộ khách. */
export function OrderDialog({ bookingId, branchId, onClose, onDone }: { bookingId: number; branchId: number; onClose: () => void; onDone: () => void }) {
  const auth = bookingAuth(bookingId)
  const { data: menu, error } = useLoad(() => api.get<MenuEntry[]>('/api/menu', { branchId }), [branchId])
  const [quantity, setQuantity] = useState<Record<number, number>>({})
  const [note, setNote] = useState('')
  const { busy, run } = useAction()
  const items = Object.entries(quantity).filter(([, q]) => q > 0).map(([id, q]) => ({ menuItemId: Number(id), quantity: q }))
  const total = items.reduce((sum, i) => sum + (menu?.find((m) => m.id === i.menuItemId)?.price ?? 0) * i.quantity, 0)
  const submit = async () => { if (await run(() => api.post(`/api/bookings/${bookingId}/service-orders`, { items, note: note || null }, auth), 'Đã gửi quầy')) onDone() }
  if (!menu) return <Modal title="Gọi món" onClose={onClose}><Loading error={error} /></Modal>
  const categories = [...new Set(menu.map((m) => m.category))]
  return (
    <Modal title="Gọi món" onClose={onClose}>
      <div className="stack">
        <p className="note note-info">Cốc nước đầu tiên của mỗi đơn được miễn phí.</p>
        {categories.map((c) => (
          <div key={c} className="stack-sm">
            <h3>{c}</h3>
            {menu.filter((m) => m.category === c).map((m) => (
              <label key={m.id} className="row between">
                <span>{m.name} <span className="muted small">{money(m.price)}</span></span>
                <input type="number" min={0} max={50} style={{ width: 76 }} value={quantity[m.id] ?? 0} onChange={(e) => setQuantity({ ...quantity, [m.id]: Math.max(0, Number(e.target.value)) })} />
              </label>
            ))}
          </div>
        ))}
        <Field label="Ghi chú"><input maxLength={500} value={note} onChange={(e) => setNote(e.target.value)} /></Field>
        <Button disabled={items.length === 0} busy={busy} onClick={submit}>Gọi món, tạm tính {money(total)}</Button>
      </div>
    </Modal>
  )
}

export function TicketDialog({ bookingId, resourceId, onClose, onDone }: { bookingId?: number; resourceId?: number; onClose: () => void; onDone: () => void }) {
  const auth = bookingId ? bookingAuth(bookingId) : undefined
  const [category, setCategory] = useState('NETWORK')
  const [description, setDescription] = useState('')
  const [files, setFiles] = useState<File[]>([])
  const [warning, setWarning] = useState<string | null>(null)
  const { busy, run } = useAction()
  const submit = async () => {
    let failed: string | null = null
    const ok = await run(async () => {
      const ticket = await api.post<Ticket>('/api/tickets', { bookingId: bookingId ?? null, resourceId: resourceId ?? null, category, description }, auth)
      for (const file of files) {
        const form = new FormData()
        form.append('file', file)
        try {
          await api.post(`/api/tickets/${ticket.id}/attachments`, form, auth)
        } catch (e) {
          failed = `${file.name}: ${e instanceof ApiError ? e.message : errorText(e)}`
        }
      }
    }, 'Đã gửi báo cáo sự cố')
    if (!ok) return
    if (failed) setWarning(`Đã gửi sự cố nhưng có ảnh không tải lên được. ${failed}`)
    else onDone()
  }
  return (
    <Modal title="Báo sự cố" onClose={warning ? onDone : onClose}>
      {warning ? <div className="stack"><p className="note">{warning}</p><Button onClick={onDone}>Đóng</Button></div> : (
        <form className="stack" onSubmit={(e) => { e.preventDefault(); void submit() }}>
          <Field label="Loại sự cố"><select value={category} onChange={(e) => setCategory(e.target.value)}>{Object.entries(CATEGORY_LABEL).map(([v, l]) => <option key={v} value={v}>{l}</option>)}</select></Field>
          <Field label="Mô tả"><textarea required rows={4} maxLength={2000} value={description} onChange={(e) => setDescription(e.target.value)} /></Field>
          <Field label="Ảnh (không bắt buộc)" hint="JPG, PNG hoặc WEBP, tối đa 5 ảnh, mỗi ảnh 5 MB"><input type="file" accept="image/jpeg,image/png,image/webp" multiple onChange={(e) => setFiles([...(e.target.files ?? [])].slice(0, 5))} /></Field>
          <Button type="submit" busy={busy}>Gửi</Button>
        </form>
      )}
    </Modal>
  )
}

export function InvoiceDialog({ bookingId, onClose }: { bookingId: number; onClose: () => void }) {
  const { data, error } = useLoad(() => api.get<Invoice>(`/api/bookings/${bookingId}/invoice`, undefined, bookingAuth(bookingId)), [bookingId])
  return (
    <Modal title="Biên lai" onClose={onClose}>
      {!data ? <Loading error={error} /> : (
        <div className="stack">
          <dl className="dl"><dt>Số</dt><dd>{data.invoiceNo}</dd><dt>Đơn</dt><dd>{data.bookingCode}</dd><dt>Khách</dt><dd>{data.customerName}</dd><dt>Lập lúc</dt><dd>{dateTime(data.issuedAt)}</dd></dl>
          <table><tbody>
            {data.lines.map((l) => <tr key={l.lineNo}><td>{l.description}</td><td className="num">{l.amount < 0 ? `−${money(-l.amount)}` : money(l.amount)}</td></tr>)}
            <tr className="total-row"><td>Tổng cộng</td><td className="num">{money(data.totalAmount)}</td></tr>
            <tr><td>Đã trả</td><td className="num">{money(data.paidAmount)}</td></tr>
          </tbody></table>
          <Button kind="ghost" className="no-print" onClick={() => window.print()}>In biên lai</Button>
        </div>
      )}
    </Modal>
  )
}
