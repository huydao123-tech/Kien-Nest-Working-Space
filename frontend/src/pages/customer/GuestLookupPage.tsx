import { useState } from 'react'
import { useNavigate } from 'react-router-dom'
import { api } from '../../lib/api'
import { guestStore } from '../../lib/auth'
import { Button, Field, useAction } from '../../lib/ui'

/** FR-BOOK-07: khách vãng lai xem đơn bằng mã đơn + SĐT. */
export function GuestLookupPage() {
  const navigate = useNavigate()
  const [code, setCode] = useState('')
  const [phone, setPhone] = useState('')
  const { busy, run } = useAction()
  const submit = () => run(async () => {
    const access = await api.post<{ accessToken: string; bookingId: number }>('/api/auth/guest', { code, phone })
    guestStore.set(access.bookingId, access.accessToken)
    navigate(`/don/${access.bookingId}`)
  })
  return (
    <div className="page page-narrow">
      <form className="card stack" onSubmit={(e) => { e.preventDefault(); void submit() }}>
        <h1>Tra cứu đơn</h1>
        <Field label="Mã đơn"><input required placeholder="BK…" value={code} onChange={(e) => setCode(e.target.value.toUpperCase())} /></Field>
        <Field label="Số điện thoại đã đặt"><input required inputMode="tel" value={phone} onChange={(e) => setPhone(e.target.value)} /></Field>
        <Button type="submit" busy={busy}>Xem đơn</Button>
      </form>
    </div>
  )
}
