import { useState } from 'react'
import { useNavigate } from 'react-router-dom'
import { api } from '../../lib/api'
import { useAuth } from '../../lib/auth'
import { CHANNEL_LABEL, dateTime, duration, PASS_STATUS } from '../../lib/format'
import type { MembershipPass, Payment } from '../../lib/types'
import { Badge, Button, Empty, Field, Modal, useAction } from '../../lib/ui'
import { PaymentBox } from './PayPage'

export function ProfilePage() {
  const { user, reload, signOut } = useAuth()
  const navigate = useNavigate()
  const [form, setForm] = useState({ fullName: user?.fullName ?? '', email: user?.email ?? '', notifyBeforeMinutes: user?.notifyBeforeMinutes ?? 15, preferredChannel: user?.preferredChannel ?? 'SMS' })
  const [password, setPassword] = useState({ currentPassword: '', newPassword: '' })
  const [paying, setPaying] = useState<MembershipPass | null>(null)
  const profile = useAction()
  const change = useAction()
  if (!user) return null

  const save = () => profile.run(async () => { await api.put('/api/auth/me', { ...form, email: form.email || null }); await reload() }, 'Đã lưu hồ sơ')
  const changePassword = async () => {
    if (await change.run(() => api.post('/api/auth/me/password', password), 'Đã đổi mật khẩu, hãy đăng nhập lại')) { signOut(); navigate('/dang-nhap') }
  }

  return (
    <div className="page stack">
      <h1>Hồ sơ</h1>
      <div className="two">
        <div className="stack">
          <form className="card stack" onSubmit={(e) => { e.preventDefault(); void save() }}>
            <h2>Thông tin</h2>
            <Field label="Số điện thoại"><input value={user.phone ?? ''} disabled /></Field>
            <Field label="Họ tên"><input required value={form.fullName} onChange={(e) => setForm({ ...form, fullName: e.target.value })} /></Field>
            <Field label="Email"><input type="email" value={form.email} onChange={(e) => setForm({ ...form, email: e.target.value })} /></Field>
            <Field label="Báo trước khi hết giờ">
              <select value={form.notifyBeforeMinutes} onChange={(e) => setForm({ ...form, notifyBeforeMinutes: Number(e.target.value) })}>{[10, 15, 30].map((m) => <option key={m} value={m}>{m} phút</option>)}</select>
            </Field>
            <Field label="Nhận thông báo qua">
              <select value={form.preferredChannel} onChange={(e) => setForm({ ...form, preferredChannel: e.target.value })}>{Object.entries(CHANNEL_LABEL).map(([v, l]) => <option key={v} value={v}>{l}</option>)}</select>
            </Field>
            <Button type="submit" busy={profile.busy}>Lưu</Button>
          </form>
          <form className="card stack" onSubmit={(e) => { e.preventDefault(); void changePassword() }}>
            <h2>Đổi mật khẩu</h2>
            <Field label="Mật khẩu hiện tại"><input required type="password" value={password.currentPassword} onChange={(e) => setPassword({ ...password, currentPassword: e.target.value })} autoComplete="current-password" /></Field>
            <Field label="Mật khẩu mới"><input required type="password" minLength={8} maxLength={72} value={password.newPassword} onChange={(e) => setPassword({ ...password, newPassword: e.target.value })} autoComplete="new-password" /></Field>
            <p className="small muted">Đổi xong, mọi thiết bị đang đăng nhập sẽ phải đăng nhập lại.</p>
            <Button type="submit" kind="ghost" busy={change.busy}>Đổi mật khẩu</Button>
          </form>
        </div>
        <div className="card stack">
          <h2>Gói thành viên</h2>
          <p>Còn dùng được: <b>{duration(user.membership?.remainingMinutes ?? 0)}</b></p>
          {user.membership?.passes.length ? user.membership.passes.map((p) => (
            <div key={p.id} className="stack-sm" style={{ borderTop: '1px solid var(--line)', paddingTop: 10 }}>
              <div className="row between"><span className="strong">{p.planName}</span><Badge value={p.status} label={PASS_STATUS[p.status]} /></div>
              {p.status === 'PENDING_PAYMENT'
                ? <Button className="btn-sm" onClick={() => setPaying(p)}>Thanh toán</Button>
                : <span className="small muted">Còn {duration(p.remainingMinutes)}, hết hạn {dateTime(p.expiresAt)}</span>}
            </div>
          )) : <Empty>Chưa có gói nào.</Empty>}
          <Button kind="soft" onClick={() => navigate('/goi-thanh-vien')}>Xem các gói</Button>
        </div>
      </div>
      {paying && (
        <Modal title={paying.planName} onClose={() => setPaying(null)}>
          <PayPass pass={paying} onPaid={() => { setPaying(null); void reload() }} />
        </Modal>
      )}
    </div>
  )
}

function PayPass({ pass, onPaid }: { pass: MembershipPass; onPaid: () => void }) {
  return <PaymentBox amount={null} start={(method) => api.post<Payment>(`/api/me/memberships/${pass.id}/payments`, { method })} onPaid={onPaid} />
}
