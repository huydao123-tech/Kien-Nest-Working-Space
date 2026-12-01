import { useState } from 'react'
import { Link } from 'react-router-dom'
import { api } from '../../lib/api'
import { guestStore, useAuth } from '../../lib/auth'
import { duration, minutesBetween, money, range, TYPE_LABEL } from '../../lib/format'
import type { Addon, AvailableResource, Booking, ResourceType } from '../../lib/types'
import { Button, Field, Modal, useAction, useLoad } from '../../lib/ui'

interface Slot { branchId: number; type: ResourceType; startAt: string; endAt: string; partySize: number }
export type HoldTarget = Slot & ({ auto: true } | { auto: false; resource: AvailableResource })

export interface Extras { addons: { addonId: number; quantity: number }[]; voucherCode: string; useMembership: boolean }

/** Chọn thiết bị thuê kèm; dùng chung cho khách đặt online và lễ tân tạo đơn. */
export function AddonPicker({ branchId, blocks, value, onChange }: { branchId: number; blocks: number; value: Record<number, number>; onChange: (v: Record<number, number>) => void }) {
  const { data } = useLoad(() => api.get<Addon[]>('/api/addons', { branchId }), [branchId])
  if (!data || data.length === 0) return null
  return (
    <fieldset className="stack-sm" style={{ border: 0, padding: 0, margin: 0 }}>
      <legend className="field-label">Thiết bị thuê kèm</legend>
      {data.map((a) => (
        <label key={a.id} className="row between">
          <span>{a.name} <span className="muted small">{money(a.pricePerBlock * blocks)} mỗi cái</span></span>
          <input type="number" min={0} max={a.stock} style={{ width: 80 }} value={value[a.id] ?? 0} onChange={(e) => onChange({ ...value, [a.id]: Math.max(0, Number(e.target.value)) })} />
        </label>
      ))}
    </fieldset>
  )
}

export const toAddons = (value: Record<number, number>) => Object.entries(value).filter(([, q]) => q > 0).map(([id, quantity]) => ({ addonId: Number(id), quantity }))

export function HoldModal({ target, onClose, onHeld }: { target: HoldTarget; onClose: () => void; onHeld: (b: Booking) => void }) {
  const { user } = useAuth()
  const customer = user?.type === 'CUSTOMER' ? user : null
  const [contact, setContact] = useState({ fullName: '', phone: '', email: '' })
  const [addons, setAddons] = useState<Record<number, number>>({})
  const [voucherCode, setVoucher] = useState('')
  const [useMembership, setUseMembership] = useState(false)
  const { busy, run } = useAction()
  const blocks = Math.ceil(minutesBetween(target.startAt, target.endAt) / 30)

  async function submit() {
    await run(async () => {
      const common = {
        startAt: target.startAt, endAt: target.endAt, partySize: target.partySize, addons: toAddons(addons), voucherCode: voucherCode.trim() || null, useMembership,
        contact: customer ? null : { fullName: contact.fullName.trim(), phone: contact.phone.trim(), email: contact.email.trim() || null },
      }
      const booking = target.auto
        ? await api.post<Booking>('/api/bookings/auto-assign', { branchId: target.branchId, type: target.type, ...common })
        : await api.post<Booking>('/api/bookings', { resourceId: target.resource.resourceId, ...common })
      if (!customer) {
        const access = await api.post<{ accessToken: string }>('/api/auth/guest', { code: booking.code, phone: contact.phone.trim() })
        guestStore.set(booking.id, access.accessToken)
      }
      onHeld(booking)
    })
  }

  return (
    <Modal title="Giữ chỗ" onClose={onClose}>
      <form className="stack" onSubmit={(e) => { e.preventDefault(); void submit() }}>
        <dl className="dl">
          <dt>Chỗ</dt><dd>{target.auto ? `${TYPE_LABEL[target.type]}, hệ thống chọn giúp` : `${target.resource.name} (${target.resource.code})`}</dd>
          <dt>Thời gian</dt><dd>{range(target.startAt, target.endAt)} ({duration(minutesBetween(target.startAt, target.endAt))})</dd>
          {!target.auto && <><dt>Tiền thuê</dt><dd>{money(target.resource.quote.total.amount)}</dd></>}
        </dl>
        {customer ? (
          <p className="note note-info">Đặt bằng tài khoản {customer.fullName}, {customer.phone}.</p>
        ) : (
          <>
            <Field label="Họ tên"><input required value={contact.fullName} onChange={(e) => setContact({ ...contact, fullName: e.target.value })} autoComplete="name" /></Field>
            <Field label="Số điện thoại" hint="Dùng để tra cứu đơn và nhận thông báo"><input required inputMode="tel" pattern="(0|\+84)[0-9]{9}" title="Số điện thoại Việt Nam, ví dụ 0912345678" value={contact.phone} onChange={(e) => setContact({ ...contact, phone: e.target.value })} autoComplete="tel" /></Field>
            <Field label="Email (không bắt buộc)"><input type="email" value={contact.email} onChange={(e) => setContact({ ...contact, email: e.target.value })} autoComplete="email" /></Field>
            <p className="small muted">Đã có tài khoản? <Link to="/dang-nhap">Đăng nhập</Link> để dùng giờ gói thành viên.</p>
          </>
        )}
        <AddonPicker branchId={target.branchId} blocks={blocks} value={addons} onChange={setAddons} />
        <Field label="Mã giảm giá (không bắt buộc)"><input value={voucherCode} disabled={useMembership} onChange={(e) => setVoucher(e.target.value.toUpperCase())} /></Field>
        {customer && (customer.membership?.remainingMinutes ?? 0) > 0 && (
          <label className="check">
            <input type="checkbox" checked={useMembership} disabled={Boolean(voucherCode.trim())} onChange={(e) => setUseMembership(e.target.checked)} />
            Dùng giờ gói thành viên (còn {duration(customer.membership!.remainingMinutes)})
          </label>
        )}
        <Button type="submit" busy={busy}>Giữ chỗ và thanh toán</Button>
      </form>
    </Modal>
  )
}
