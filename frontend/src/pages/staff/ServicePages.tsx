import { useEffect, useState } from 'react'
import { useNavigate } from 'react-router-dom'
import { api } from '../../lib/api'
import { useAuth } from '../../lib/auth'
import { CATEGORY_LABEL, COMP_LABEL, COMP_STATUS, dateTime, money, ORDER_LABEL, PRIORITY_LABEL, range, TICKET_LABEL, time } from '../../lib/format'
import type { BookingSummary, Compensation, ServiceOrder, Ticket } from '../../lib/types'
import { Badge, Button, Empty, Field, Loading, Modal, useAction, useLoad } from '../../lib/ui'
import { TicketDialog } from '../customer/BookingPage'
import { useBranch } from './branch'

/** Tự tải lại danh sách mỗi 10 giây khi trang đang mở. */
function usePolling(reload: () => void) {
  useEffect(() => {
    const timer = setInterval(reload, 10_000)
    return () => clearInterval(timer)
  }, [reload])
}

// ---------- Gọi món ----------

export function OrdersPage() {
  const { branch } = useBranch()
  const { data, error, reload } = useLoad(() => api.get<ServiceOrder[]>('/api/service-orders', { branchId: branch.id }), [branch.id])
  const [rejecting, setRejecting] = useState<number | null>(null)
  const [reason, setReason] = useState('')
  const { busy, run } = useAction()
  usePolling(reload)
  const act = async (id: number, path: string, body?: unknown) => { if (await run(() => api.post(`/api/service-orders/${id}/${path}`, body))) { setRejecting(null); reload() } }
  if (!data) return <Loading error={error} retry={reload} />
  return (
    <div className="stack">
      <h1>Gọi món</h1>
      {data.length === 0 ? <div className="card"><Empty>Không có món nào đang chờ.</Empty></div> : (
        <div className="lists">
          {data.map((o) => (
            <div key={o.id} className="card stack-sm">
              <div className="row between"><h2>{o.resourceCode}</h2><Badge value={o.status} label={ORDER_LABEL[o.status]} /></div>
              <span className="small muted">{o.bookingCode}, gọi lúc {time(o.createdAt)}</span>
              <ul style={{ margin: 0, paddingLeft: 18 }}>{o.items.map((i, k) => <li key={k}>{i.quantity} {i.name}{i.freeDrink && ' (miễn phí)'}</li>)}</ul>
              {o.note && <p className="note note-info">{o.note}</p>}
              <div className="row between">
                <span className="strong">{money(o.total)}</span>
                <div className="actions">
                  <Button kind="ghost" className="btn-sm" onClick={() => { setRejecting(o.id); setReason('') }}>Từ chối</Button>
                  {o.status === 'NEW' && <Button kind="soft" className="btn-sm" busy={busy} onClick={() => act(o.id, 'prepare')}>Nhận làm</Button>}
                  <Button className="btn-sm" busy={busy} onClick={() => act(o.id, 'deliver')}>Đã giao</Button>
                </div>
              </div>
            </div>
          ))}
        </div>
      )}
      {rejecting && (
        <Modal title="Từ chối đơn gọi món" onClose={() => setRejecting(null)}>
          <form className="stack" onSubmit={(e) => { e.preventDefault(); void act(rejecting, 'reject', { reason }) }}>
            <Field label="Lý do (khách sẽ thấy)"><input required maxLength={255} value={reason} onChange={(e) => setReason(e.target.value)} /></Field>
            <Button type="submit" busy={busy}>Từ chối</Button>
          </form>
        </Modal>
      )}
    </div>
  )
}

// ---------- Sự cố ----------

const NEXT: Record<string, string[]> = { OPEN: ['IN_PROGRESS', 'ON_HOLD', 'RESOLVED', 'CLOSED'], IN_PROGRESS: ['ON_HOLD', 'RESOLVED'], ON_HOLD: ['IN_PROGRESS', 'RESOLVED'], RESOLVED: ['IN_PROGRESS', 'CLOSED'], CLOSED: [] }

export function TicketsPage() {
  const { branch } = useBranch()
  const [openOnly, setOpenOnly] = useState(true)
  const { data, error, reload } = useLoad(() => api.get<Ticket[]>('/api/tickets', { branchId: branch.id, openOnly }), [branch.id, openOnly])
  const [picked, setPicked] = useState<Ticket | null>(null)
  const [creating, setCreating] = useState(false)
  usePolling(reload)
  return (
    <div className="stack">
      <div className="row between">
        <h1>Sự cố</h1>
        <div className="row">
          <label className="check"><input type="checkbox" checked={openOnly} onChange={(e) => setOpenOnly(e.target.checked)} />Chỉ sự cố chưa xong</label>
          <Button onClick={() => setCreating(true)}>Ghi sự cố</Button>
        </div>
      </div>
      {!data ? <Loading error={error} retry={reload} /> : data.length === 0 ? <div className="card"><Empty>Không có sự cố nào.</Empty></div> : (
        <div className="card card-tight scroll-x">
          <table>
            <thead><tr><th>Vị trí</th><th>Sự cố</th><th>Ưu tiên</th><th>Trạng thái</th><th>Người xử lý</th><th>Báo lúc</th></tr></thead>
            <tbody>{data.map((t) => (
              <tr key={t.id}>
                <td className="strong">{t.resourceCode}</td>
                <td><button type="button" className="link" style={{ textAlign: 'left' }} onClick={() => setPicked(t)}>{CATEGORY_LABEL[t.category]}: {t.description}</button></td>
                <td><Badge value={t.priority} label={PRIORITY_LABEL[t.priority]} /></td>
                <td><Badge value={t.status} label={TICKET_LABEL[t.status]} /></td>
                <td>{t.assigneeName ?? <span className="muted">Chưa có</span>}</td>
                <td className="nowrap">{dateTime(t.createdAt)}</td>
              </tr>
            ))}</tbody>
          </table>
        </div>
      )}
      {picked && <TicketModal ticket={picked} onClose={() => setPicked(null)} onChanged={() => { setPicked(null); reload() }} />}
      {creating && <CreateTicket onClose={() => setCreating(false)} onDone={() => { setCreating(false); reload() }} />}
    </div>
  )
}

interface ResourceRow { id: number; code: string; name: string; status: string; needsCleaning: boolean }

function CreateTicket({ onClose, onDone }: { onClose: () => void; onDone: () => void }) {
  const { data } = useLoad(() => api.get<ResourceRow[]>('/api/resources'), [])
  const [resourceId, setResourceId] = useState<number | null>(null)
  if (resourceId) return <TicketDialog resourceId={resourceId} onClose={onClose} onDone={onDone} />
  return (
    <Modal title="Chọn vị trí gặp sự cố" onClose={onClose}>
      {!data ? <Loading /> : <div className="chips">{data.map((r) => <button key={r.id} type="button" className="chip" onClick={() => setResourceId(r.id)}>{r.code}</button>)}</div>}
    </Modal>
  )
}

function TicketModal({ ticket, onClose, onChanged }: { ticket: Ticket; onClose: () => void; onChanged: () => void }) {
  const { user } = useAuth()
  const [status, setStatus] = useState(ticket.status)
  const [priority, setPriority] = useState(ticket.priority)
  const [resolution, setResolution] = useState(ticket.resolution ?? '')
  const { busy, run } = useAction()
  const save = async () => { if (await run(() => api.put(`/api/tickets/${ticket.id}`, { status, priority, resolution: resolution || null }), 'Đã cập nhật')) onChanged() }
  const take = async () => { if (await run(() => api.post(`/api/tickets/${ticket.id}/assign`, { staffId: user!.id }), 'Đã nhận xử lý')) onChanged() }
  return (
    <Modal title={`Sự cố tại ${ticket.resourceCode}`} onClose={onClose}>
      <form className="stack" onSubmit={(e) => { e.preventDefault(); void save() }}>
        <p>{ticket.description}</p>
        {ticket.attachments.length > 0 && <div className="row">{ticket.attachments.map((url) => <a key={url} href={url} target="_blank" rel="noreferrer"><img src={url} alt="Ảnh sự cố" style={{ width: 110, height: 80, objectFit: 'cover', borderRadius: 8 }} /></a>)}</div>}
        <dl className="dl"><dt>Báo lúc</dt><dd>{dateTime(ticket.createdAt)}</dd>{ticket.resolvedAt && <><dt>Xong lúc</dt><dd>{dateTime(ticket.resolvedAt)}</dd></>}</dl>
        {ticket.status !== 'CLOSED' && (
          <>
            {ticket.assigneeId !== user?.id && <Button kind="soft" busy={busy} onClick={take}>Tôi nhận xử lý</Button>}
            <div className="grid-form">
              <Field label="Trạng thái"><select value={status} onChange={(e) => setStatus(e.target.value)}>{[ticket.status, ...NEXT[ticket.status]].map((s) => <option key={s} value={s}>{TICKET_LABEL[s]}</option>)}</select></Field>
              <Field label="Ưu tiên"><select value={priority} onChange={(e) => setPriority(e.target.value)}>{Object.entries(PRIORITY_LABEL).map(([v, l]) => <option key={v} value={v}>{l}</option>)}</select></Field>
            </div>
            <Field label="Cách xử lý (khách sẽ thấy)"><textarea rows={3} maxLength={500} required={status === 'RESOLVED'} value={resolution} onChange={(e) => setResolution(e.target.value)} /></Field>
            <Button type="submit" busy={busy}>Lưu</Button>
          </>
        )}
      </form>
    </Modal>
  )
}

// ---------- Bảo trì ----------

interface Window { id: number; resourceId: number; resourceCode: string; startAt: string; endAt: string; reason: string; createdBy: string | null }

export function MaintenancePage() {
  const { user } = useAuth()
  const { data: resources, reload: reloadResources } = useLoad(() => api.get<ResourceRow[]>('/api/resources'), [])
  const { data: windows, error, reload } = useLoad(() => api.get<Window[]>('/api/admin/maintenance-windows'), [])
  const [affected, setAffected] = useState<ResourceRow | null>(null)
  const [form, setForm] = useState({ resourceId: '', startAt: '', endAt: '', reason: '' })
  const { busy, run } = useAction()
  const canEdit = user?.role !== 'RECEPTIONIST'
  const create = async () => {
    if (await run(() => api.post('/api/admin/maintenance-windows', { ...form, resourceId: Number(form.resourceId), startAt: `${form.startAt}:00`, endAt: `${form.endAt}:00` }), 'Đã lên lịch bảo trì')) {
      setForm({ resourceId: '', startAt: '', endAt: '', reason: '' })
      reload()
    }
  }
  const toggle = async (r: ResourceRow) => { if (await run(() => api.post(`/api/resources/${r.id}/${r.status === 'MAINTENANCE' ? 'reactivate' : 'maintenance'}`), 'Đã cập nhật')) { reloadResources(); if (r.status !== 'MAINTENANCE') setAffected(r) } }
  return (
    <div className="stack">
      <h1>Bảo trì</h1>
      {canEdit && (
        <form className="card grid-form" onSubmit={(e) => { e.preventDefault(); void create() }}>
          <Field label="Vị trí"><select required value={form.resourceId} onChange={(e) => setForm({ ...form, resourceId: e.target.value })}><option value="" disabled>Chọn</option>{resources?.map((r) => <option key={r.id} value={r.id}>{r.code}, {r.name}</option>)}</select></Field>
          <Field label="Từ"><input type="datetime-local" required value={form.startAt} onChange={(e) => setForm({ ...form, startAt: e.target.value })} /></Field>
          <Field label="Đến"><input type="datetime-local" required value={form.endAt} onChange={(e) => setForm({ ...form, endAt: e.target.value })} /></Field>
          <Field label="Lý do"><input required maxLength={255} value={form.reason} onChange={(e) => setForm({ ...form, reason: e.target.value })} /></Field>
          <Button type="submit" busy={busy}>Lên lịch bảo trì</Button>
        </form>
      )}
      <div className="card card-tight scroll-x">
        <div className="card-head"><h2>Lịch bảo trì sắp tới</h2></div>
        {!windows ? <Loading error={error} /> : windows.length === 0 ? <Empty>Chưa có lịch nào.</Empty> : (
          <table><tbody>{windows.map((w) => (
            <tr key={w.id}><td className="strong">{w.resourceCode}</td><td>{dateTime(w.startAt)} đến {dateTime(w.endAt)}</td><td>{w.reason}</td><td className="num">{canEdit && <Button kind="danger" className="btn-sm" busy={busy} onClick={async () => { if (await run(() => api.del(`/api/admin/maintenance-windows/${w.id}`), 'Đã xóa lịch')) reload() }}>Xóa</Button>}</td></tr>
          ))}</tbody></table>
        )}
      </div>
      <div className="card card-tight scroll-x">
        <div className="card-head"><h2>Trạng thái vị trí</h2></div>
        <table>
          <thead><tr><th>Mã</th><th>Tên</th><th>Trạng thái</th><th /></tr></thead>
          <tbody>{resources?.map((r) => (
            <tr key={r.id}>
              <td className="strong">{r.code}</td><td>{r.name}</td>
              <td><Badge value={r.status} label={r.status === 'ACTIVE' ? (r.needsCleaning ? 'Cần dọn' : 'Đang khai thác') : r.status === 'MAINTENANCE' ? 'Bảo trì' : 'Ngưng'} /></td>
              <td><div className="actions">
                <Button kind="ghost" className="btn-sm" onClick={() => setAffected(r)}>Đơn bị ảnh hưởng</Button>
                {canEdit && r.status !== 'INACTIVE' && <Button kind={r.status === 'MAINTENANCE' ? 'soft' : 'danger'} className="btn-sm" busy={busy} onClick={() => toggle(r)}>{r.status === 'MAINTENANCE' ? 'Mở lại' : 'Bảo trì ngay'}</Button>}
              </div></td>
            </tr>
          ))}</tbody>
        </table>
      </div>
      {affected && <AffectedModal resource={affected} onClose={() => setAffected(null)} />}
    </div>
  )
}

/** FR-OPS-07: đơn đã thanh toán trên vị trí, để quầy đổi chỗ hoặc hoàn tiền. */
function AffectedModal({ resource, onClose }: { resource: ResourceRow; onClose: () => void }) {
  const navigate = useNavigate()
  const { user } = useAuth()
  const { data, error } = useLoad(() => api.get<BookingSummary[]>(`/api/resources/${resource.id}/affected-bookings`), [resource.id])
  return (
    <Modal title={`Đơn đã đặt ${resource.code}`} onClose={onClose}>
      {!data ? <Loading error={error} /> : data.length === 0 ? <Empty>Không có đơn nào bị ảnh hưởng.</Empty> : (
        <div className="stack-sm">{data.map((b) => (
          <div key={b.id} className="row between"><span>{b.code}, {b.customerName}<br /><span className="small muted">{range(b.startAt, b.endAt)}</span></span>{user?.role !== 'TECHNICIAN' && <Button className="btn-sm" onClick={() => navigate(`/nhan-vien/don/${b.id}`)}>Xử lý</Button>}</div>
        ))}</div>
      )}
    </Modal>
  )
}

// ---------- Đền bù ----------

export function CompensationsPage() {
  const { branch } = useBranch()
  const { user } = useAuth()
  const navigate = useNavigate()
  const [status, setStatus] = useState('')
  const { data, error, reload } = useLoad(() => api.get<Compensation[]>('/api/compensations', { branchId: branch.id, status }), [branch.id, status])
  const { busy, run } = useAction()
  const [rejecting, setRejecting] = useState<number | null>(null)
  const [reason, setReason] = useState('')
  const manager = user?.role === 'ADMIN' || user?.role === 'MANAGER'
  const act = async (id: number, path: string, body?: unknown) => { if (await run(() => api.post(`/api/compensations/${id}/${path}`, body), 'Đã ghi nhận')) { setRejecting(null); reload() } }
  return (
    <div className="stack">
      <div className="row between"><h1>Đền bù</h1>
        <select aria-label="Lọc" style={{ width: 200 }} value={status} onChange={(e) => setStatus(e.target.value)}><option value="">Tất cả</option>{Object.entries(COMP_STATUS).map(([v, l]) => <option key={v} value={v}>{l}</option>)}</select>
      </div>
      <p className="muted">Tạo đền bù từ trang chi tiết đơn. Khoản vượt hạn mức của lễ tân cần quản lý duyệt.</p>
      {!data ? <Loading error={error} retry={reload} /> : data.length === 0 ? <div className="card"><Empty>Chưa có khoản đền bù nào.</Empty></div> : (
        <div className="card card-tight scroll-x">
          <table>
            <thead><tr><th>Đơn</th><th>Hình thức</th><th className="num">Giá trị</th><th>Lý do</th><th>Người tạo</th><th>Trạng thái</th><th /></tr></thead>
            <tbody>{data.map((c) => (
              <tr key={c.id}>
                <td><button type="button" className="link" onClick={() => navigate(`/nhan-vien/don/${c.bookingId}`)}>{c.bookingCode}</button></td>
                <td>{COMP_LABEL[c.type]}{c.voucherCode && <div className="small muted">{c.voucherCode}</div>}</td>
                <td className="num">{c.type === 'FREE_DRINK' ? `${c.value} cốc` : c.type === 'FREE_MINUTES' ? `${c.value} phút` : money(c.value)}</td>
                <td>{c.reason}</td><td>{c.createdBy}</td>
                <td><Badge value={c.status} label={COMP_STATUS[c.status]} /></td>
                <td>{manager && c.status === 'PENDING' && <div className="actions"><Button kind="ghost" className="btn-sm" onClick={() => { setRejecting(c.id); setReason('') }}>Từ chối</Button><Button className="btn-sm" busy={busy} onClick={() => act(c.id, 'approve')}>Duyệt</Button></div>}</td>
              </tr>
            ))}</tbody>
          </table>
        </div>
      )}
      {rejecting && (
        <Modal title="Từ chối đền bù" onClose={() => setRejecting(null)}>
          <form className="stack" onSubmit={(e) => { e.preventDefault(); void act(rejecting, 'reject', { reason }) }}><Field label="Lý do"><input required maxLength={255} value={reason} onChange={(e) => setReason(e.target.value)} /></Field><Button type="submit" busy={busy}>Từ chối</Button></form>
        </Modal>
      )}
    </div>
  )
}
