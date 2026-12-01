import { useState } from 'react'
import { useNavigate, useParams } from 'react-router-dom'
import { api } from '../../lib/api'
import { COMP_LABEL, dateTime, duration, METHOD_LABEL, minutesBetween, money, ORDER_LABEL, range, STATUS_LABEL, TYPE_LABEL } from '../../lib/format'
import type { AvailableResource, Booking, BookingSummary, Compensation, Page, PaymentMethod, ResourceType, ServiceOrder } from '../../lib/types'
import { Badge, Button, Empty, Field, Loading, Modal, useAction, useLoad, useToast } from '../../lib/ui'
import { ChargeTable } from '../customer/ChargeTable'
import { InvoiceDialog, OrderDialog, TicketDialog } from '../customer/BookingPage'
import { useBranch } from './branch'

/** FR-OPS-02: tìm đơn theo mã đơn, SĐT, trạng thái, ngày. */
export function BookingSearchPage() {
  const navigate = useNavigate()
  const [filter, setFilter] = useState({ text: '', status: '', day: '' })
  const [query, setQuery] = useState(filter)
  const [page, setPage] = useState(0)
  const text = query.text.trim()
  const isCode = /^bk/i.test(text)
  const nextDay = query.day ? new Date(new Date(`${query.day}T00:00:00`).getTime() + 86_400_000) : null
  const { data, error, reload } = useLoad(() => api.get<Page<BookingSummary>>('/api/bookings', {
    code: isCode ? text : '', phone: isCode ? '' : text, status: query.status, page, size: 20,
    from: query.day ? `${query.day}T00:00:00` : '',
    to: nextDay ? `${nextDay.getFullYear()}-${String(nextDay.getMonth() + 1).padStart(2, '0')}-${String(nextDay.getDate()).padStart(2, '0')}T00:00:00` : '',
  }), [query, page])
  return (
    <div className="stack">
      <h1>Đơn đặt chỗ</h1>
      <form className="card grid-form" onSubmit={(e) => { e.preventDefault(); setPage(0); setQuery(filter) }}>
        <Field label="Mã đơn hoặc số điện thoại"><input value={filter.text} onChange={(e) => setFilter({ ...filter, text: e.target.value })} placeholder="BK… hoặc 09…" /></Field>
        <Field label="Ngày"><input type="date" value={filter.day} onChange={(e) => setFilter({ ...filter, day: e.target.value })} /></Field>
        <Field label="Trạng thái">
          <select value={filter.status} onChange={(e) => setFilter({ ...filter, status: e.target.value })}>
            <option value="">Mọi trạng thái</option>
            {Object.entries(STATUS_LABEL).map(([v, l]) => <option key={v} value={v}>{l}</option>)}
          </select>
        </Field>
        <Button type="submit">Tìm</Button>
      </form>
      {!data ? <Loading error={error} retry={reload} /> : data.items.length === 0 ? <div className="card"><Empty>Không có đơn phù hợp.</Empty></div> : (
        <div className="card card-tight scroll-x">
          <table>
            <thead><tr><th>Mã đơn</th><th>Khách</th><th>Chỗ</th><th>Thời gian</th><th>Trạng thái</th><th className="num">Tổng</th></tr></thead>
            <tbody>
              {data.items.map((b) => (
                <tr key={b.id} style={{ cursor: 'pointer' }} onClick={() => navigate(`/nhan-vien/don/${b.id}`)}>
                  <td><a href={`#/nhan-vien/don/${b.id}`} onClick={(e) => e.stopPropagation()}>{b.code}</a>{b.channel === 'WALK_IN' && <span className="badge tone-gray" style={{ marginLeft: 6 }}>tại quầy</span>}</td>
                  <td>{b.customerName}<div className="small muted">{b.customerPhone}</div></td>
                  <td>{b.resourceCode}</td>
                  <td className="nowrap">{range(b.startAt, b.endAt)}</td>
                  <td><Badge value={b.status} /></td>
                  <td className="num">{money(b.totalAmount)}</td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      )}
      {data && data.totalPages > 1 && (
        <div className="row">
          <Button kind="ghost" disabled={page === 0} onClick={() => setPage(page - 1)}>Trang trước</Button>
          <span>Trang {page + 1}/{data.totalPages}, {data.totalElements} đơn</span>
          <Button kind="ghost" disabled={page + 1 >= data.totalPages} onClick={() => setPage(page + 1)}>Trang sau</Button>
        </div>
      )}
    </div>
  )
}

type Dialog = 'pay' | 'swap' | 'extend' | 'cancel' | 'order' | 'ticket' | 'compensate' | 'invoice' | null

/** Xử lý một đơn tại quầy: check-in/out, thu tiền, đổi chỗ, gia hạn, gọi món, đền bù (UC14–UC18). */
export function BookingDeskPage() {
  const id = Number(useParams().id)
  const { data: booking, error, reload } = useLoad(() => api.get<Booking>(`/api/bookings/${id}`), [id])
  const { data: orders, reload: reloadOrders } = useLoad(() => api.get<ServiceOrder[]>(`/api/bookings/${id}/service-orders`), [id])
  const [dialog, setDialog] = useState<Dialog>(null)
  const { busy, run } = useAction()
  if (!booking) return <Loading error={error} retry={reload} />
  const refresh = () => { setDialog(null); reload(); reloadOrders() }
  const act = async (path: string, done: string) => { if (await run(() => api.post(`/api/bookings/${id}/${path}`), done)) refresh() }
  const inUse = booking.status === 'CHECKED_IN' || booking.status === 'OVERSTAY'
  const confirmed = booking.status === 'CONFIRMED'
  const due = booking.pendingChange?.amountDue ?? booking.outstandingAmount
  const payable = due > 0 && ['HELD', 'CONFIRMED', 'CHECKED_IN', 'OVERSTAY', 'CHECKED_OUT'].includes(booking.status)

  return (
    <div className="stack">
      <div className="row between">
        <div className="row"><h1>{booking.code}</h1><Badge value={booking.status} />{booking.channel === 'WALK_IN' && <Badge value="NORMAL" label="Tạo tại quầy" />}</div>
        <div className="row">
          {confirmed && <Button busy={busy} onClick={() => act('check-in', 'Đã check-in')}>Check-in</Button>}
          {inUse && <Button busy={busy} onClick={() => act('check-out', 'Đã check-out')}>Check-out</Button>}
          {payable && <Button kind={booking.status === 'CHECKED_OUT' || booking.status === 'HELD' ? 'primary' : 'soft'} onClick={() => setDialog('pay')}>Thu {money(due)}</Button>}
        </div>
      </div>
      <div className="two">
        <div className="stack">
          <div className="card stack">
            <dl className="dl">
              <dt>Khách</dt><dd>{booking.customerName}, {booking.customerPhone}</dd>
              <dt>Chỗ</dt><dd>{booking.resourceName} ({booking.resourceCode}), {TYPE_LABEL[booking.resourceType]}</dd>
              <dt>Thời gian</dt><dd>{range(booking.startAt, booking.endAt)} ({duration(minutesBetween(booking.startAt, booking.endAt))})</dd>
              <dt>Số người</dt><dd>{booking.partySize}</dd>
              {booking.addons.length > 0 && <><dt>Thuê kèm</dt><dd>{booking.addons.map((a) => `${a.name} ×${a.quantity}`).join(', ')}</dd></>}
              {booking.holdExpiresAt && booking.status === 'HELD' && <><dt>Giữ chỗ tới</dt><dd>{dateTime(booking.holdExpiresAt)}</dd></>}
              {booking.checkedInAt && <><dt>Giờ vào</dt><dd>{dateTime(booking.checkedInAt)}</dd></>}
              {booking.checkedOutAt && <><dt>Giờ ra</dt><dd>{dateTime(booking.checkedOutAt)}</dd></>}
            </dl>
            {booking.pendingChange && <p className="note">Khách đang đổi sang {range(booking.pendingChange.startAt, booking.pendingChange.endAt)}, chờ trả {money(booking.pendingChange.amountDue)} tới {dateTime(booking.pendingChange.expiresAt)}.</p>}
            <div className="row">
              {inUse && <Button kind="ghost" onClick={() => setDialog('extend')}>Gia hạn</Button>}
              {inUse && <Button kind="ghost" onClick={() => setDialog('order')}>Gọi món hộ</Button>}
              {(confirmed || booking.status === 'CHECKED_IN') && !booking.pendingChange && <Button kind="ghost" onClick={() => setDialog('swap')}>Đổi chỗ</Button>}
              {(confirmed || inUse) && <Button kind="ghost" onClick={() => setDialog('ticket')}>Ghi sự cố</Button>}
              {!['HELD', 'FAILED', 'EXPIRED'].includes(booking.status) && <Button kind="ghost" onClick={() => setDialog('compensate')}>Đền bù</Button>}
              {!['HELD', 'FAILED', 'EXPIRED', 'CANCELLED', 'REFUND_PENDING', 'REFUNDED'].includes(booking.status) && <Button kind="ghost" onClick={() => setDialog('invoice')}>Biên lai</Button>}
              {confirmed && <Button kind="danger" onClick={() => setDialog('cancel')}>Hủy đơn</Button>}
            </div>
          </div>
          {orders && orders.length > 0 && (
            <div className="card card-tight">
              <div className="card-head"><h2>Món đã gọi</h2></div>
              <table><tbody>{orders.map((o) => (
                <tr key={o.id}><td>{o.items.map((i) => `${i.quantity} ${i.name}${i.freeDrink ? ' (miễn phí)' : ''}`).join(', ')}</td><td><Badge value={o.status} label={ORDER_LABEL[o.status]} /></td><td className="num">{money(o.total)}</td></tr>
              ))}</tbody></table>
            </div>
          )}
        </div>
        <div className="card"><h2 style={{ marginBottom: 8 }}>Tiền của đơn</h2><ChargeTable booking={booking} /></div>
      </div>

      {dialog === 'pay' && <PayDialog id={id} amount={due} onClose={() => setDialog(null)} onDone={refresh} />}
      {dialog === 'swap' && <SwapDialog booking={booking} onClose={() => setDialog(null)} onDone={refresh} />}
      {dialog === 'extend' && <ExtendDialog booking={booking} onClose={() => setDialog(null)} onDone={refresh} />}
      {dialog === 'cancel' && (
        <Modal title="Hủy đơn" onClose={() => setDialog(null)}>
          <div className="stack"><p>Hoàn 100% ({money(booking.paidAmount)}). Chỉ hủy được khi còn ít nhất 2 giờ trước giờ bắt đầu.</p><Button kind="danger" busy={busy} onClick={() => act('cancel', 'Đã hủy đơn')}>Hủy đơn</Button></div>
        </Modal>
      )}
      {dialog === 'order' && <OrderDialog bookingId={id} branchId={booking.branchId!} onClose={() => setDialog(null)} onDone={refresh} />}
      {dialog === 'ticket' && <TicketDialog bookingId={id} onClose={() => setDialog(null)} onDone={refresh} />}
      {dialog === 'compensate' && <CompensateDialog bookingId={id} onClose={() => setDialog(null)} onDone={refresh} />}
      {dialog === 'invoice' && <InvoiceDialog bookingId={id} onClose={() => setDialog(null)} />}
    </div>
  )
}

interface DialogProps { onClose: () => void; onDone: () => void }

function PayDialog({ id, amount, onClose, onDone }: DialogProps & { id: number; amount: number }) {
  const [method, setMethod] = useState<PaymentMethod>('CASH')
  const { busy, run } = useAction()
  const submit = async () => { if (await run(() => api.post(`/api/bookings/${id}/counter-payments`, { method, amount }), `Đã thu ${money(amount)}`)) onDone() }
  return (
    <Modal title="Thu tiền tại quầy" onClose={onClose}>
      <div className="stack">
        <p className="timer">{money(amount)}</p>
        <div className="chips">{(['CASH', 'POS'] as PaymentMethod[]).map((m) => <button key={m} type="button" className={`chip ${m === method ? 'on' : ''}`} onClick={() => setMethod(m)}>{METHOD_LABEL[m]}</button>)}</div>
        <Button busy={busy} onClick={submit}>Đã nhận đủ tiền</Button>
        <a href={`#/thanh-toan/${id}`}>Khách quét VietQR tại quầy</a>
      </div>
    </Modal>
  )
}

function ExtendDialog({ booking, onClose, onDone }: DialogProps & { booking: Booking }) {
  const [minutes, setMinutes] = useState(30)
  const end = new Date(new Date(booking.endAt).getTime() + minutes * 60_000)
  const newEndAt = `${end.getFullYear()}-${String(end.getMonth() + 1).padStart(2, '0')}-${String(end.getDate()).padStart(2, '0')}T${String(end.getHours()).padStart(2, '0')}:${String(end.getMinutes()).padStart(2, '0')}:00`
  const { data, error } = useLoad(() => api.get<{ amount: number; available: boolean }>(`/api/bookings/${booking.id}/extension-quote`, { newEndAt }), [newEndAt])
  const { busy, run } = useAction()
  return (
    <Modal title="Gia hạn" onClose={onClose}>
      <div className="stack">
        <div className="chips">{[30, 60, 90, 120].map((m) => <button key={m} type="button" className={`chip ${m === minutes ? 'on' : ''}`} onClick={() => setMinutes(m)}>+{duration(m)}</button>)}</div>
        {error ? <p className="note">{error}</p> : data && (data.available ? <p>Phí: <b>{money(data.amount)}</b>, tới {newEndAt.slice(11, 16)}</p> : <p className="note">Đã có khách đặt tiếp. Hãy đổi chỗ cho khách trước.</p>)}
        <Button disabled={!data?.available} busy={busy} onClick={async () => { if (await run(() => api.post(`/api/bookings/${booking.id}/extend`, { newEndAt }), 'Đã gia hạn')) onDone() }}>Gia hạn</Button>
      </div>
    </Modal>
  )
}

/** FR-OPS-04, BR-08: đổi chỗ; liệt kê mọi loại chỗ còn trống trong khung giờ của đơn. */
function SwapDialog({ booking, onClose, onDone }: DialogProps & { booking: Booking }) {
  const { branch } = useBranch()
  const [resourceId, setResourceId] = useState<number | null>(null)
  const [centerFault, setCenterFault] = useState(false)
  const [reason, setReason] = useState('')
  const { busy, run } = useAction()
  const { data } = useLoad(async () => {
    const same = await api.get<AvailableResource[]>(`/api/bookings/${booking.id}/alternatives`)
    const startAt = new Date(booking.startAt) < new Date() ? null : booking.startAt
    if (!startAt) return same
    const types: ResourceType[] = ['HOT_DESK', 'FIXED_DESK', 'FOCUS_BOOTH', 'MEETING_ROOM', 'EVENT_SPACE']
    const others = await Promise.all(types.filter((t) => t !== booking.resourceType).map((type) => api.get<AvailableResource[]>('/api/availability', { branchId: branch.id, type, startAt, endAt: booking.endAt, partySize: booking.partySize }).catch(() => [])))
    return [...same, ...others.flat()]
  }, [booking.id])
  const submit = async () => { if (await run(() => api.post(`/api/bookings/${booking.id}/swap`, { resourceId, centerFault, reason }), 'Đã đổi chỗ')) onDone() }
  return (
    <Modal title="Đổi chỗ" onClose={onClose}>
      <form className="stack" onSubmit={(e) => { e.preventDefault(); void submit() }}>
        <Field label="Chỗ mới" hint={data && data.length === 0 ? 'Không còn chỗ trống phù hợp' : undefined}>
          <select required value={resourceId ?? ''} onChange={(e) => setResourceId(Number(e.target.value))}>
            <option value="" disabled>Chọn chỗ</option>
            {data?.map((r) => <option key={r.resourceId} value={r.resourceId}>{r.code}, {TYPE_LABEL[r.type]}</option>)}
          </select>
        </Field>
        <label className="check"><input type="checkbox" checked={centerFault} onChange={(e) => setCenterFault(e.target.checked)} />Lỗi do trung tâm, miễn phí chênh lệch</label>
        <Field label="Lý do"><input required maxLength={500} value={reason} onChange={(e) => setReason(e.target.value)} /></Field>
        {!centerFault && <p className="small muted">Chỗ mới đắt hơn thì phần chênh cộng vào khoản còn nợ của đơn. Rẻ hơn thì không hoàn.</p>}
        <Button type="submit" busy={busy}>Đổi chỗ</Button>
      </form>
    </Modal>
  )
}

function CompensateDialog({ bookingId, onClose, onDone }: DialogProps & { bookingId: number }) {
  const [type, setType] = useState('FREE_DRINK')
  const [value, setValue] = useState(1)
  const [reason, setReason] = useState('')
  const { busy, run } = useAction()
  const toast = useToast()
  const unit = type === 'FREE_DRINK' ? 'Số cốc' : type === 'FREE_MINUTES' ? 'Số phút' : 'Số tiền (VND)'
  const submit = async () => {
    const ok = await run(async () => {
      const c = await api.post<Compensation>('/api/compensations', { bookingId, type, value, reason })
      toast(c.status === 'PENDING' ? 'Vượt hạn mức, đã gửi quản lý duyệt' : c.voucherCode ? `Đã đền bù, mã ${c.voucherCode}` : 'Đã đền bù')
    })
    if (ok) onDone()
  }
  return (
    <Modal title="Đền bù cho khách" onClose={onClose}>
      <form className="stack" onSubmit={(e) => { e.preventDefault(); void submit() }}>
        <Field label="Hình thức"><select value={type} onChange={(e) => { setType(e.target.value); setValue(e.target.value === 'FREE_DRINK' ? 1 : e.target.value === 'FREE_MINUTES' ? 30 : 50_000) }}>{Object.entries(COMP_LABEL).map(([v, l]) => <option key={v} value={v}>{l}</option>)}</select></Field>
        <Field label={unit}><input type="number" min={1} required value={value} onChange={(e) => setValue(Number(e.target.value))} /></Field>
        <Field label="Lý do"><input required maxLength={500} value={reason} onChange={(e) => setReason(e.target.value)} /></Field>
        <Button type="submit" busy={busy}>Đền bù</Button>
      </form>
    </Modal>
  )
}
