import { useState, type ReactNode } from 'react'
import { Link, useLocation, useNavigate } from 'react-router-dom'
import { api } from '../../lib/api'
import { useAuth } from '../../lib/auth'
import type { AuthResponse } from '../../lib/types'
import { Button, Field, useAction } from '../../lib/ui'

function useAfterLogin() {
  const { signIn } = useAuth()
  const navigate = useNavigate()
  const from = (useLocation().state as { from?: string } | null)?.from ?? '/don-cua-toi'
  return (response: AuthResponse) => { signIn(response); navigate(from, { replace: true }) }
}

function Frame({ title, children }: { title: string; children: ReactNode }) {
  return <div className="page page-narrow"><div className="card stack"><h1>{title}</h1>{children}</div></div>
}

/** Ô SĐT kèm nút gửi mã OTP. */
function OtpFields({ phone, setPhone, otp, setOtp }: { phone: string; setPhone: (v: string) => void; otp: string; setOtp: (v: string) => void }) {
  const { busy, run } = useAction()
  return (
    <>
      <Field label="Số điện thoại"><input required inputMode="tel" value={phone} onChange={(e) => setPhone(e.target.value)} autoComplete="tel" /></Field>
      <Field label="Mã OTP" hint="Môi trường thử: mã in trong log của backend">
        <div className="row" style={{ flexWrap: 'nowrap' }}>
          <input required inputMode="numeric" value={otp} onChange={(e) => setOtp(e.target.value)} autoComplete="one-time-code" />
          <Button kind="ghost" disabled={!phone} busy={busy} onClick={() => run(() => api.post('/api/auth/otp', { phone }), 'Đã gửi mã OTP')}>Gửi mã</Button>
        </div>
      </Field>
    </>
  )
}

export function LoginPage() {
  const after = useAfterLogin()
  const [mode, setMode] = useState<'password' | 'otp'>('password')
  const [login, setLogin] = useState('')
  const [password, setPassword] = useState('')
  const [phone, setPhone] = useState('')
  const [otp, setOtp] = useState('')
  const { busy, run } = useAction()
  const submit = () => run(async () => after(mode === 'password'
    ? await api.post<AuthResponse>('/api/auth/login', { login, password })
    : await api.post<AuthResponse>('/api/auth/login/otp', { phone, otp })))
  return (
    <Frame title="Đăng nhập">
      <div className="tabs">
        <button type="button" className={`tab ${mode === 'password' ? 'on' : ''}`} onClick={() => setMode('password')}>Mật khẩu</button>
        <button type="button" className={`tab ${mode === 'otp' ? 'on' : ''}`} onClick={() => setMode('otp')}>Mã OTP</button>
      </div>
      <form className="stack" onSubmit={(e) => { e.preventDefault(); void submit() }}>
        {mode === 'password' ? (
          <>
            <Field label="Số điện thoại hoặc email"><input required value={login} onChange={(e) => setLogin(e.target.value)} autoComplete="username" /></Field>
            <Field label="Mật khẩu"><input required type="password" value={password} onChange={(e) => setPassword(e.target.value)} autoComplete="current-password" /></Field>
          </>
        ) : <OtpFields phone={phone} setPhone={setPhone} otp={otp} setOtp={setOtp} />}
        <Button type="submit" busy={busy}>Đăng nhập</Button>
      </form>
      <p className="small row between"><Link to="/quen-mat-khau">Quên mật khẩu</Link><Link to="/dang-ky">Tạo tài khoản</Link></p>
    </Frame>
  )
}

export function RegisterPage() {
  const after = useAfterLogin()
  const [mode, setMode] = useState<'phone' | 'email'>('phone')
  const [form, setForm] = useState({ fullName: '', email: '', password: '' })
  const [phone, setPhone] = useState('')
  const [otp, setOtp] = useState('')
  const { busy, run } = useAction()
  const submit = () => run(async () => after(mode === 'phone'
    ? await api.post<AuthResponse>('/api/auth/register/phone', { phone, otp, fullName: form.fullName, password: form.password, email: form.email || null })
    : await api.post<AuthResponse>('/api/auth/register/email', { phone, email: form.email, fullName: form.fullName, password: form.password })))
  return (
    <Frame title="Tạo tài khoản">
      <div className="tabs">
        <button type="button" className={`tab ${mode === 'phone' ? 'on' : ''}`} onClick={() => setMode('phone')}>Số điện thoại</button>
        <button type="button" className={`tab ${mode === 'email' ? 'on' : ''}`} onClick={() => setMode('email')}>Email</button>
      </div>
      <form className="stack" onSubmit={(e) => { e.preventDefault(); void submit() }}>
        <Field label="Họ tên"><input required value={form.fullName} onChange={(e) => setForm({ ...form, fullName: e.target.value })} autoComplete="name" /></Field>
        {mode === 'phone' ? <OtpFields phone={phone} setPhone={setPhone} otp={otp} setOtp={setOtp} /> : <Field label="Số điện thoại"><input required inputMode="tel" value={phone} onChange={(e) => setPhone(e.target.value)} /></Field>}
        <Field label={mode === 'phone' ? 'Email (không bắt buộc)' : 'Email'}><input type="email" required={mode === 'email'} value={form.email} onChange={(e) => setForm({ ...form, email: e.target.value })} autoComplete="email" /></Field>
        <Field label="Mật khẩu" hint="Tối thiểu 8 ký tự"><input required type="password" minLength={8} maxLength={72} value={form.password} onChange={(e) => setForm({ ...form, password: e.target.value })} autoComplete="new-password" /></Field>
        {mode === 'phone' && <p className="small muted">Đăng ký bằng số đã từng đặt chỗ thì các đơn cũ tự vào tài khoản.</p>}
        <Button type="submit" busy={busy}>Tạo tài khoản</Button>
      </form>
    </Frame>
  )
}

export function ForgotPage() {
  const after = useAfterLogin()
  const [phone, setPhone] = useState('')
  const [otp, setOtp] = useState('')
  const [newPassword, setNewPassword] = useState('')
  const { busy, run } = useAction()
  const submit = () => run(async () => after(await api.post<AuthResponse>('/api/auth/password/reset', { phone, otp, newPassword })), 'Đã đặt lại mật khẩu')
  return (
    <Frame title="Đặt lại mật khẩu">
      <form className="stack" onSubmit={(e) => { e.preventDefault(); void submit() }}>
        <OtpFields phone={phone} setPhone={setPhone} otp={otp} setOtp={setOtp} />
        <Field label="Mật khẩu mới" hint="Tối thiểu 8 ký tự"><input required type="password" minLength={8} maxLength={72} value={newPassword} onChange={(e) => setNewPassword(e.target.value)} autoComplete="new-password" /></Field>
        <Button type="submit" busy={busy}>Đặt lại và đăng nhập</Button>
      </form>
    </Frame>
  )
}
