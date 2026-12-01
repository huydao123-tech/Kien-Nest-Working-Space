import { useState } from 'react'
import { useNavigate } from 'react-router-dom'
import { api } from '../../lib/api'
import { useAuth } from '../../lib/auth'
import { dateTime, METHOD_LABEL, money, REFUND_REASON, REFUND_STATUS } from '../../lib/format'
import type { Page, Refund } from '../../lib/types'
import { Button, Empty, Field, Loading, useAction, useLoad } from '../../lib/ui'

// ---------- Hoàn tiền ----------

export function RefundsPage() {
  const navigate = useNavigate()
  const [status, setStatus] = useState('REQUESTED')
  const { data, error, reload } = useLoad(() => api.get<Refund[]>('/api/refunds', { status }), [status])
  const { busy, run } = useAction()
  const act = async (id: number, path: string, done: string) => { if (await run(() => api.post(`/api/refunds/${id}/${path}`), done)) reload() }
  return (
    <div className="stack">
      <h1>Hoàn tiền</h1>
      <div className="tabs">{Object.entries(REFUND_STATUS).map(([v, l]) => <button key={v} type="button" className={`tab ${v === status ? 'on' : ''}`} onClick={() => setStatus(v)}>{l}</button>)}</div>
      <p className="muted small">Tiền trả online được hoàn tự động qua cổng. Tiền mặt và POS thì hoàn cho khách tại quầy rồi bấm xác nhận.</p>
      {!data ? <Loading error={error} retry={reload} /> : data.length === 0 ? <div className="card"><Empty>Không có yêu cầu nào.</Empty></div> : (
        <div className="card card-tight scroll-x">
          <table>
            <thead><tr><th>Đơn</th><th className="num">Số tiền</th><th>Lý do</th><th>Trả qua</th><th>Yêu cầu lúc</th><th>Ghi chú</th><th /></tr></thead>
            <tbody>{data.map((r) => (
              <tr key={r.id}>
                <td><button type="button" className="link" onClick={() => navigate(`/nhan-vien/don/${r.bookingId}`)}>{r.bookingCode}</button></td>
                <td className="num strong">{money(r.amount)}</td><td>{REFUND_REASON[r.reason] ?? r.reason}</td><td>{METHOD_LABEL[r.method]}</td>
                <td className="nowrap">{dateTime(r.requestedAt)}</td>
                <td className="small">{r.completedAt ? `Xong ${dateTime(r.completedAt)}` : r.lastError ? `Lỗi ${r.attempts} lần: ${r.lastError}` : ''}</td>
                <td><div className="actions">
                  {r.status === 'FAILED' && <Button kind="soft" className="btn-sm" busy={busy} onClick={() => act(r.id, 'retry', 'Sẽ thử hoàn lại')}>Thử lại</Button>}
                  {(r.status === 'REQUESTED' || r.status === 'FAILED') && <Button kind="ghost" className="btn-sm" busy={busy} onClick={() => act(r.id, 'complete', 'Đã xác nhận hoàn tay')}>Đã hoàn tay</Button>}
                </div></td>
              </tr>
            ))}</tbody>
          </table>
        </div>
      )}
    </div>
  )
}

// ---------- Tham số ----------

interface Setting { key: string; label: string; unit: string; value: string; min: string; max: string; overridden: boolean }

export function SettingsPage() {
  const { user } = useAuth()
  const { data, error, reload } = useLoad(() => api.get<Setting[]>('/api/admin/settings'), [])
  if (!data) return <Loading error={error} retry={reload} />
  return (
    <div className="stack">
      <h1>Tham số hệ thống</h1>
      <p className="muted">Áp dụng ngay cho thao tác mới ở mọi chi nhánh, không ảnh hưởng đơn đã tạo.{user?.role !== 'ADMIN' && ' Chỉ quản trị được sửa.'}</p>
      <div className="card card-tight">
        <table><tbody>{data.map((s) => <SettingRow key={s.key} setting={s} editable={user?.role === 'ADMIN'} onSaved={reload} />)}</tbody></table>
      </div>
    </div>
  )
}

function SettingRow({ setting, editable, onSaved }: { setting: Setting; editable: boolean; onSaved: () => void }) {
  const [value, setValue] = useState(setting.value)
  const { busy, run } = useAction()
  const save = async () => { if (await run(() => api.put(`/api/admin/settings/${setting.key}`, { value }), 'Đã lưu')) onSaved() }
  return (
    <tr>
      <td>{setting.label}<div className="small muted">Từ {setting.min} đến {setting.max} {setting.unit}</div></td>
      <td style={{ width: 130 }}><input type="number" step="any" aria-label={setting.label} disabled={!editable} value={value} onChange={(e) => setValue(e.target.value)} /></td>
      <td style={{ width: 60 }}>{setting.unit}</td>
      <td style={{ width: 110 }} className="num">{editable && <Button className="btn-sm" disabled={value === setting.value} busy={busy} onClick={save}>Lưu</Button>}</td>
    </tr>
  )
}

// ---------- Nhật ký ----------

interface Audit { id: number; actorName: string | null; action: string; entityType: string; entityId: number; before: string | null; after: string | null; reason: string | null; createdAt: string }
const ACTIONS: Record<string, string> = {
  BOOKING_SWAPPED: 'Đổi chỗ', COUNTER_PAYMENT: 'Thu tiền tại quầy', MEMBERSHIP_SOLD: 'Bán gói thành viên', COMPENSATION_PROPOSED: 'Đề xuất đền bù', COMPENSATION_APPROVED: 'Duyệt đền bù',
  COMPENSATION_REJECTED: 'Từ chối đền bù', REFUND_COMPLETED: 'Xác nhận hoàn tiền', REFUND_RETRIED: 'Thử hoàn lại', RESOURCE_MAINTENANCE: 'Chuyển bảo trì', MAINTENANCE_SCHEDULED: 'Lên lịch bảo trì',
  SETTING_CHANGED: 'Sửa tham số', PRICE_RULE_CHANGED: 'Sửa bảng giá',
}

export function AuditPage() {
  const [action, setAction] = useState('')
  const [page, setPage] = useState(0)
  const { data, error, reload } = useLoad(() => api.get<Page<Audit>>('/api/admin/audit-logs', { action, page, size: 30 }), [action, page])
  return (
    <div className="stack">
      <h1>Nhật ký thao tác</h1>
      <div className="card"><Field label="Thao tác"><select value={action} onChange={(e) => { setAction(e.target.value); setPage(0) }}><option value="">Tất cả</option>{Object.entries(ACTIONS).map(([v, l]) => <option key={v} value={v}>{l}</option>)}</select></Field></div>
      {!data ? <Loading error={error} retry={reload} /> : data.items.length === 0 ? <div className="card"><Empty>Chưa có thao tác nào.</Empty></div> : (
        <div className="card card-tight scroll-x">
          <table>
            <thead><tr><th>Lúc</th><th>Ai</th><th>Thao tác</th><th>Đối tượng</th><th>Trước</th><th>Sau</th><th>Lý do</th></tr></thead>
            <tbody>{data.items.map((a) => (
              <tr key={a.id}><td className="nowrap">{dateTime(a.createdAt)}</td><td>{a.actorName ?? 'Hệ thống'}</td><td>{ACTIONS[a.action] ?? a.action}</td><td className="nowrap">{a.entityType} #{a.entityId}</td><td className="small">{a.before}</td><td className="small">{a.after}</td><td>{a.reason}</td></tr>
            ))}</tbody>
          </table>
        </div>
      )}
      {data && data.totalPages > 1 && <div className="row"><Button kind="ghost" disabled={page === 0} onClick={() => setPage(page - 1)}>Trang trước</Button><span>Trang {page + 1}/{data.totalPages}</span><Button kind="ghost" disabled={page + 1 >= data.totalPages} onClick={() => setPage(page + 1)}>Trang sau</Button></div>}
    </div>
  )
}

