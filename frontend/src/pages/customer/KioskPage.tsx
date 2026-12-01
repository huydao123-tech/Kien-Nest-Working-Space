import { useState } from 'react'
import { api } from '../../lib/api'
import { money, time } from '../../lib/format'
import type { BookingStatus, Branch } from '../../lib/types'
import { Button, errorText, Field, QrInput, useLoad } from '../../lib/ui'

interface Result { code: string; resourceCode: string; status: BookingStatus; endAt: string; outstandingAmount: number }

/** Màn hình đặt ở cửa: khách tự quét QR để vào / ra (FR-CHK-01, FR-CHK-06). */
export function KioskPage() {
  const { data: branches } = useLoad(() => api.get<Branch[]>('/api/branches'), [])
  const [chosen, setChosen] = useState<number | null>(null)
  const branchId = chosen ?? branches?.[0]?.id ?? null
  const [mode, setMode] = useState<'in' | 'out'>('in')
  const [message, setMessage] = useState<{ text: string; ok: boolean } | null>(null)

  async function scan(qrToken: string) {
    try {
      const r = await api.post<Result>(`/api/kiosk/check-${mode === 'in' ? 'ins' : 'outs'}`, { qrToken, branchId }, { token: null })
      setMessage({
        ok: true,
        text: mode === 'in'
          ? `Mời vào. Chỗ ${r.resourceCode}, sử dụng tới ${time(r.endAt)}.`
          : r.outstandingAmount > 0 ? `Còn ${money(r.outstandingAmount)} cần thanh toán. Trả online hoặc tại quầy.` : 'Cảm ơn bạn, hẹn gặp lại.',
      })
    } catch (e) {
      setMessage({ ok: false, text: errorText(e) })
    }
  }

  return (
    <div className="kiosk">
      <div className="card stack">
        <h1>{mode === 'in' ? 'Quét mã để vào' : 'Quét mã để ra'}</h1>
        <div className="chips">
          <button type="button" className={`chip ${mode === 'in' ? 'on' : ''}`} onClick={() => { setMode('in'); setMessage(null) }}>Vào (check-in)</button>
          <button type="button" className={`chip ${mode === 'out' ? 'on' : ''}`} onClick={() => { setMode('out'); setMessage(null) }}>Ra (check-out)</button>
        </div>
        <QrInput onCode={scan} />
        {message && <p className={`note ${message.ok ? 'note-info' : ''}`} role="alert">{message.text}</p>}
        {message && <Button kind="ghost" onClick={() => setMessage(null)}>Khách tiếp theo</Button>}
        <Field label="Chi nhánh đặt máy">
          <select value={branchId ?? ''} onChange={(e) => setChosen(Number(e.target.value))}>{branches?.map((b) => <option key={b.id} value={b.id}>{b.name}</option>)}</select>
        </Field>
      </div>
    </div>
  )
}
