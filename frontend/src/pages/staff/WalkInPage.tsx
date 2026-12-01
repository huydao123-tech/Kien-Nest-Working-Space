import { useState } from 'react'
import { useNavigate } from 'react-router-dom'
import { api } from '../../lib/api'
import { addMinutes, duration, isoDate, METHOD_LABEL, minutesBetween, money, RESOURCE_TYPES, toIso, TYPE_LABEL } from '../../lib/format'
import type { AvailableResource, Booking, ResourceType } from '../../lib/types'
import { Button, Empty, Field, Loading, useAction, useLoad } from '../../lib/ui'
import { AddonPicker, toAddons } from '../customer/HoldModal'
import { useBranch } from './branch'

/** Mốc 30 phút đang chạy: khách tới lúc 9:12 thì đơn bắt đầu 9:00 nếu chưa quá 5 phút, không thì 9:30. */
function currentSlot() {
  const now = Date.now()
  const floor = Math.floor(now / 1_800_000) * 1_800_000
  return toIso(new Date(now - floor <= 5 * 60_000 ? floor : floor + 1_800_000))
}

/** FR-OPS-01: lễ tân tạo đơn cho khách tới quầy. */
export function WalkInPage() {
  const { branch } = useBranch()
  const navigate = useNavigate()
  const [type, setType] = useState<ResourceType>('HOT_DESK')
  const [start, setStart] = useState(currentSlot)
  const [minutes, setMinutes] = useState(60)
  const [partySize, setPartySize] = useState(1)
  const [resourceId, setResourceId] = useState<number | null>(null)
  const [contact, setContact] = useState({ fullName: '', phone: '' })
  const [addons, setAddons] = useState<Record<number, number>>({})
  const [voucherCode, setVoucher] = useState('')
  const [method, setMethod] = useState<'' | 'CASH' | 'POS'>('CASH')
  const [checkInNow, setCheckInNow] = useState(true)
  const { busy, run } = useAction()
  const endAt = addMinutes(start, minutes)
  const { data, error } = useLoad(() => api.get<AvailableResource[]>('/api/availability', { branchId: branch.id, type, startAt: start, endAt, partySize }), [branch.id, type, start, endAt, partySize])
  const picked = data?.find((r) => r.resourceId === resourceId)

  const submit = () => run(async () => {
    const booking = await api.post<Booking>('/api/walk-ins', {
      booking: { resourceId, startAt: start, endAt, partySize, contact: { ...contact, email: null }, addons: toAddons(addons), voucherCode: voucherCode.trim() || null, useMembership: false },
      paymentMethod: method || null, checkInNow: Boolean(method) && checkInNow,
    })
    navigate(`/nhan-vien/don/${booking.id}`)
  }, 'Đã tạo đơn')

  return (
    <div className="stack">
      <h1>Tạo đơn tại quầy</h1>
      <div className="two">
        <div className="stack">
          <div className="card grid-form">
            <Field label="Loại chỗ"><select value={type} onChange={(e) => { setType(e.target.value as ResourceType); setResourceId(null) }}>{RESOURCE_TYPES.map((t) => <option key={t} value={t}>{TYPE_LABEL[t]}</option>)}</select></Field>
            <Field label="Ngày"><input type="date" min={isoDate(new Date())} value={start.slice(0, 10)} onChange={(e) => e.target.value && setStart(`${e.target.value}T${start.slice(11)}`)} /></Field>
            <Field label="Bắt đầu"><input type="time" step={1800} value={start.slice(11, 16)} onChange={(e) => e.target.value && setStart(`${start.slice(0, 10)}T${e.target.value}:00`)} /></Field>
            <Field label="Thời lượng"><select value={minutes} onChange={(e) => setMinutes(Number(e.target.value))}>{[60, 90, 120, 150, 180, 240, 300, 360, 480].map((m) => <option key={m} value={m}>{duration(m)}</option>)}</select></Field>
            <Field label="Số người"><input type="number" min={1} value={partySize} onChange={(e) => setPartySize(Math.max(1, Number(e.target.value)))} /></Field>
          </div>
          {error ? <p className="note">{error}</p> : !data ? <Loading /> : data.length === 0 ? <div className="card"><Empty>Không còn chỗ trống trong khung giờ này.</Empty></div> : (
            <div className="seat-list">
              {data.map((r) => (
                <button key={r.resourceId} type="button" aria-pressed={r.resourceId === resourceId} className="seat" style={r.resourceId === resourceId ? { borderColor: 'var(--brand)', background: 'var(--brand-soft)' } : undefined} onClick={() => setResourceId(r.resourceId)}>
                  <span className="strong">{r.code}</span><span className="small muted">{r.name}, {r.zoneName}</span><span className="price">{money(r.quote.total.amount)}</span>
                </button>
              ))}
            </div>
          )}
        </div>
        <form className="card stack" onSubmit={(e) => { e.preventDefault(); void submit() }}>
          <h2>{picked ? `${picked.code}, ${money(picked.quote.total.amount)}` : 'Chọn chỗ ở bên trái'}</h2>
          <Field label="Họ tên khách"><input required value={contact.fullName} onChange={(e) => setContact({ ...contact, fullName: e.target.value })} /></Field>
          <Field label="Số điện thoại"><input required inputMode="tel" value={contact.phone} onChange={(e) => setContact({ ...contact, phone: e.target.value })} /></Field>
          <AddonPicker branchId={branch.id} blocks={Math.ceil(minutesBetween(start, endAt) / 30)} value={addons} onChange={setAddons} />
          <Field label="Mã giảm giá"><input value={voucherCode} onChange={(e) => setVoucher(e.target.value.toUpperCase())} /></Field>
          <Field label="Thanh toán">
            <select value={method} onChange={(e) => setMethod(e.target.value as typeof method)}>
              <option value="CASH">{METHOD_LABEL.CASH}</option><option value="POS">{METHOD_LABEL.POS}</option><option value="">Giữ chỗ, thu sau</option>
            </select>
          </Field>
          <label className="check"><input type="checkbox" checked={Boolean(method) && checkInNow} disabled={!method} onChange={(e) => setCheckInNow(e.target.checked)} />Check-in luôn</label>
          <Button type="submit" disabled={!picked} busy={busy}>{method ? 'Thu tiền và tạo đơn' : 'Giữ chỗ'}</Button>
        </form>
      </div>
    </div>
  )
}
