import { useState } from 'react'
import { Link, useLocation, useNavigate } from 'react-router-dom'
import { api } from '../../lib/api'
import { useAuth } from '../../lib/auth'
import type { AuthResponse } from '../../lib/types'
import { Button, Field, useAction } from '../../lib/ui'

export function StaffLoginPage() {
  const { signIn } = useAuth()
  const navigate = useNavigate()
  const from = (useLocation().state as { from?: string } | null)?.from ?? '/nhan-vien'
  const [email, setEmail] = useState('')
  const [password, setPassword] = useState('')
  const { busy, run } = useAction()
  const submit = () => run(async () => {
    signIn(await api.post<AuthResponse>('/api/auth/staff/login', { email, password }))
    navigate(from, { replace: true })
  })
  return (
    <div className="kiosk">
      <form className="card stack" style={{ maxWidth: 420 }} onSubmit={(e) => { e.preventDefault(); void submit() }}>
        <h1>Nhân viên đăng nhập</h1>
        <Field label="Email"><input required type="email" value={email} onChange={(e) => setEmail(e.target.value)} autoComplete="username" /></Field>
        <Field label="Mật khẩu"><input required type="password" value={password} onChange={(e) => setPassword(e.target.value)} autoComplete="current-password" /></Field>
        <Button type="submit" busy={busy}>Đăng nhập</Button>
        <Link to="/" className="small">Về trang khách</Link>
      </form>
    </div>
  )
}
