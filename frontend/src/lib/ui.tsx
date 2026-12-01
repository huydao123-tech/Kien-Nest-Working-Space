import qrcode from 'qrcode-generator'
import { createContext, useCallback, useContext, useEffect, useMemo, useRef, useState, type ButtonHTMLAttributes, type ReactNode } from 'react'
import { ApiError } from './api'
import { STATUS_LABEL } from './format'
import type { BookingStatus } from './types'

// ---------- Nút, ô nhập ----------

export function Button({ kind = 'primary', busy, children, ...rest }: ButtonHTMLAttributes<HTMLButtonElement> & { kind?: 'primary' | 'ghost' | 'danger' | 'soft'; busy?: boolean }) {
  return (
    <button type="button" {...rest} className={`btn btn-${kind} ${rest.className ?? ''}`} disabled={rest.disabled || busy}>
      {busy ? 'Đang xử lý…' : children}
    </button>
  )
}

export function Field({ label, hint, children }: { label: string; hint?: string; children: ReactNode }) {
  return (
    <label className="field">
      <span className="field-label">{label}</span>
      {children}
      {hint && <span className="field-hint">{hint}</span>}
    </label>
  )
}

export function Empty({ children }: { children: ReactNode }) {
  return <p className="empty">{children}</p>
}

// ---------- Nhãn trạng thái ----------

const TONE: Record<string, string> = {
  HELD: 'amber', CONFIRMED: 'blue', CHECKED_IN: 'green', OVERSTAY: 'red', CHECKED_OUT: 'amber', COMPLETED: 'gray', CANCELLED: 'gray', NO_SHOW: 'gray',
  FAILED: 'red', EXPIRED: 'gray', REFUND_PENDING: 'amber', REFUNDED: 'gray', NEW: 'amber', PREPARING: 'blue', DELIVERED: 'green', REJECTED: 'gray',
  OPEN: 'amber', IN_PROGRESS: 'blue', ON_HOLD: 'gray', RESOLVED: 'green', CLOSED: 'gray', HIGH: 'red', NORMAL: 'gray', LOW: 'gray', PENDING: 'amber',
  APPROVED: 'green', ACTIVE: 'green', MAINTENANCE: 'amber', INACTIVE: 'gray', LOCKED: 'red', PAUSED: 'gray', STOPPED: 'gray', REQUESTED: 'amber',
  PROCESSING: 'blue', PENDING_PAYMENT: 'amber', EXPIRED_PASS: 'gray', USED_UP: 'gray',
}

export function Badge({ value, label }: { value: string; label?: string }) {
  return <span className={`badge tone-${TONE[value] ?? 'gray'}`}>{label ?? STATUS_LABEL[value as BookingStatus] ?? value}</span>
}

// ---------- Hộp thoại ----------

export function Modal({ title, onClose, children, wide }: { title: string; onClose: () => void; children: ReactNode; wide?: boolean }) {
  const ref = useRef<HTMLDivElement>(null)
  useEffect(() => {
    const onKey = (e: KeyboardEvent) => e.key === 'Escape' && onClose()
    window.addEventListener('keydown', onKey)
    ref.current?.focus()
    return () => window.removeEventListener('keydown', onKey)
  }, [onClose])
  return (
    <div className="modal-back" onMouseDown={(e) => e.target === e.currentTarget && onClose()}>
      <div className={`modal ${wide ? 'modal-wide' : ''}`} role="dialog" aria-modal="true" aria-label={title} tabIndex={-1} ref={ref}>
        <header className="modal-head">
          <h2>{title}</h2>
          <button type="button" className="icon-btn" aria-label="Đóng" onClick={onClose}>×</button>
        </header>
        <div className="modal-body">{children}</div>
      </div>
    </div>
  )
}

// ---------- Thông báo góc màn hình ----------

type Toast = { id: number; text: string; tone: 'ok' | 'error' }
const ToastContext = createContext<(text: string, tone?: 'ok' | 'error') => void>(() => {})

export function ToastProvider({ children }: { children: ReactNode }) {
  const [toasts, setToasts] = useState<Toast[]>([])
  const push = useCallback((text: string, tone: 'ok' | 'error' = 'ok') => {
    const id = Date.now() + Math.random()
    setToasts((all) => [...all, { id, text, tone }])
    setTimeout(() => setToasts((all) => all.filter((t) => t.id !== id)), 5000)
  }, [])
  return (
    <ToastContext.Provider value={push}>
      {children}
      <div className="toasts" role="status">
        {toasts.map((t) => <div key={t.id} className={`toast toast-${t.tone}`}>{t.text}</div>)}
      </div>
    </ToastContext.Provider>
  )
}

export const useToast = () => useContext(ToastContext)

export const errorText = (e: unknown) => (e instanceof ApiError ? e.message : 'Có lỗi xảy ra, vui lòng thử lại.')

// ---------- Tải dữ liệu, chạy thao tác ----------

export function useLoad<T>(load: () => Promise<T>, deps: unknown[]) {
  const [data, setData] = useState<T | null>(null)
  const [error, setError] = useState<string | null>(null)
  const [version, setVersion] = useState(0)
  const reload = useCallback(() => setVersion((v) => v + 1), [])
  useEffect(() => {
    let alive = true
    load().then(
      (value) => { if (alive) { setData(value); setError(null) } },
      (e) => { if (alive) setError(errorText(e)) },
    )
    return () => { alive = false }
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [...deps, version])
  return { data, error, reload, setData }
}

/** Chạy một thao tác ghi: khóa nút khi đang chạy, báo lỗi của backend. */
export function useAction() {
  const toast = useToast()
  const [busy, setBusy] = useState(false)
  const run = useCallback(async (action: () => Promise<unknown>, done?: string) => {
    setBusy(true)
    try {
      await action()
      if (done) toast(done)
      return true
    } catch (e) {
      toast(errorText(e), 'error')
      return false
    } finally {
      setBusy(false)
    }
  }, [toast])
  return { busy, run }
}

export function Loading({ error, retry }: { error?: string | null; retry?: () => void }) {
  if (!error) return <p className="empty">Đang tải…</p>
  return (
    <p className="empty">
      {error} {retry && <button type="button" className="link" onClick={retry}>Thử lại</button>}
    </p>
  )
}

/** Giây còn lại tới mốc `until`, cập nhật mỗi giây; không âm. */
export function useCountdown(until: string | null) {
  const compute = useCallback(() => (until ? Math.max(0, Math.floor((new Date(until).getTime() - Date.now()) / 1000)) : 0), [until])
  const [left, setLeft] = useState(compute)
  useEffect(() => {
    setLeft(compute())
    const timer = setInterval(() => setLeft(compute()), 1000)
    return () => clearInterval(timer)
  }, [compute])
  return left
}

export const clock = (seconds: number) => `${Math.floor(seconds / 60)}:${String(seconds % 60).padStart(2, '0')}`

// ---------- Mã QR ----------

export function Qr({ text, size = 200 }: { text: string; size?: number }) {
  const svg = useMemo(() => {
    const qr = qrcode(0, 'M')
    qr.addData(text)
    qr.make()
    return qr.createSvgTag({ scalable: true, margin: 2 })
  }, [text])
  return <div className="qr" style={{ width: size, height: size }} role="img" aria-label="Mã QR" dangerouslySetInnerHTML={{ __html: svg }} />
}

/** Quét QR: máy quét gõ như bàn phím vào ô nhập; trình duyệt hỗ trợ thì quét bằng camera. */
export function QrInput({ onCode, busy }: { onCode: (code: string) => void; busy?: boolean }) {
  const [value, setValue] = useState('')
  const [camera, setCamera] = useState(false)
  const video = useRef<HTMLVideoElement>(null)
  const supported = 'BarcodeDetector' in window
  const toast = useToast()

  useEffect(() => {
    if (!camera) return
    let stream: MediaStream | null = null
    let stop = false
    const scan = async () => {
      try {
        stream = await navigator.mediaDevices.getUserMedia({ video: { facingMode: 'environment' } })
        if (!video.current || stop) return
        video.current.srcObject = stream
        await video.current.play()
        // BarcodeDetector chưa có trong kiểu DOM của TypeScript.
        const detector = new (window as unknown as { BarcodeDetector: new (o: object) => { detect: (v: HTMLVideoElement) => Promise<{ rawValue: string }[]> } }).BarcodeDetector({ formats: ['qr_code'] })
        while (!stop) {
          const found = await detector.detect(video.current)
          if (found.length) { setCamera(false); onCode(found[0].rawValue); return }
          await new Promise((r) => setTimeout(r, 300))
        }
      } catch {
        toast('Không mở được camera', 'error')
        setCamera(false)
      }
    }
    void scan()
    return () => { stop = true; stream?.getTracks().forEach((t) => t.stop()) }
  }, [camera, onCode, toast])

  return (
    <div className="qr-input">
      <form onSubmit={(e) => { e.preventDefault(); if (value.trim()) { onCode(value.trim()); setValue('') } }}>
        <input autoFocus placeholder="Quét hoặc dán mã QR" aria-label="Mã QR" value={value} onChange={(e) => setValue(e.target.value)} />
        <Button type="submit" busy={busy}>Xác nhận</Button>
      </form>
      {supported && <Button kind="ghost" onClick={() => setCamera((c) => !c)}>{camera ? 'Tắt camera' : 'Quét bằng camera'}</Button>}
      {camera && <video ref={video} muted playsInline className="qr-video" />}
    </div>
  )
}
