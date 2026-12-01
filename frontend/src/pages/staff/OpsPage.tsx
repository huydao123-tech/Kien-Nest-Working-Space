import { useEffect, useState } from 'react'
import { useNavigate } from 'react-router-dom'
import { api } from '../../lib/api'
import { useAuth } from '../../lib/auth'
import { LIVE_LABEL, money, time, TYPE_LABEL } from '../../lib/format'
import type { Booking, Dashboard, LiveBooking, LiveResource, LiveStatus } from '../../lib/types'
import { Badge, Button, Empty, Loading, Modal, QrInput, useAction, useLoad, useToast } from '../../lib/ui'
import { useBranch } from './branch'

const LEGEND = Object.keys(LIVE_LABEL) as LiveStatus[]

/** FR-OPS-03: màn hình vận hành, tự tải lại khi backend báo có thay đổi (SSE). */
export function OpsPage() {
  const { branch } = useBranch()
  const { user } = useAuth()
  const navigate = useNavigate()
  const { data, error, reload } = useLoad(() => api.get<Dashboard>('/api/ops/dashboard', { branchId: branch.id }), [branch.id])
  const [live, setLive] = useState(false)
  const [picked, setPicked] = useState<LiveResource | null>(null)
  const [scan, setScan] = useState<'in' | 'out' | null>(null)
  const frontDesk = user?.role !== 'TECHNICIAN'

  useEffect(() => {
    let stop: () => void = () => {}
    let retry: ReturnType<typeof setTimeout>
    const connect = () => {
      stop = api.stream(`/api/ops/stream?branchId=${branch.id}`, (event) => {
        if (event === 'connected') setLive(true)
        else reload()
      }, () => { setLive(false); retry = setTimeout(() => { reload(); connect() }, 5000) })
    }
    connect()
    return () => { stop(); clearTimeout(retry) }
  }, [branch.id, reload])

  if (!data) return <Loading error={error} retry={reload} />
  const zones = [...new Map(data.resources.map((r) => [r.zoneId, { id: r.zoneId, name: r.zoneName, floor: r.floor }])).values()]
  const open = (id: number) => navigate(`/nhan-vien/don/${id}`)

  return (
    <div className="stack">
      <div className="row between">
        <div className="row"><h1>Màn hình vận hành</h1><span className={`badge ${live ? 'tone-green' : 'tone-amber'}`}>{live ? 'Trực tiếp' : 'Đang kết nối lại'}</span></div>
        {frontDesk && (
          <div className="row">
            <Button onClick={() => setScan('in')}>Check-in</Button>
            <Button kind="ghost" onClick={() => setScan('out')}>Check-out</Button>
            <Button kind="soft" onClick={() => navigate('/nhan-vien/walk-in')}>Tạo đơn tại quầy</Button>
          </div>
        )}
      </div>
      <div className="stats">
        <div className="stat"><b>{data.inUse.length}</b>Đang sử dụng</div>
        <div className="stat"><b>{data.upcoming.length}</b>Sắp đến (2 giờ tới)</div>
        <div className="stat"><b>{data.endingSoon.length}</b>Sắp hết giờ</div>
        <div className={`stat ${data.overstay.length ? 'alert' : ''}`}><b>{data.overstay.length}</b>Quá giờ</div>
        <div className="stat"><b>{data.openOrders}</b>Món chờ phục vụ</div>
        <div className="stat"><b>{data.openTickets}</b>Sự cố chưa xong</div>
      </div>

      <div className="card stack">
        <div className="legend">{LEGEND.map((s) => <span key={s}><i className={`s-${s}`} />{LIVE_LABEL[s]}</span>)}</div>
        {zones.map((z) => (
          <div key={z.id} className="stack-sm">
            <h3>{z.name}, tầng {z.floor}</h3>
            <div className="plan">
              {data.resources.filter((r) => r.zoneId === z.id).map((r, i) => (
                <button key={r.id} type="button" className={`plan-seat s-${r.status}`} style={{ left: `${r.posX ?? 8 + (i % 8) * 12}%`, top: `${r.posY ?? 90}%` }} onClick={() => setPicked(r)}>
                  {r.code}<small>{r.booking && ['OCCUPIED', 'ENDING_SOON', 'OVERSTAY'].includes(r.status) ? `tới ${time(r.booking.endAt)}` : LIVE_LABEL[r.status]}</small>
                </button>
              ))}
            </div>
          </div>
        ))}
      </div>

      {frontDesk && (
        <div className="lists">
          <List title="Quá giờ" items={data.overstay} onOpen={open} />
          <List title="Sắp hết giờ" items={data.endingSoon} onOpen={open} />
          <List title="Sắp đến" items={data.upcoming} onOpen={open} />
          <List title="Đang sử dụng" items={data.inUse} onOpen={open} />
          <List title="Đã ra, chờ thu tiền" items={data.awaitingPayment} onOpen={open} />
        </div>
      )}

      {picked && <ResourceModal resource={picked} frontDesk={frontDesk} onClose={() => setPicked(null)} onChanged={() => { setPicked(null); reload() }} onOpen={open} />}
      {scan && <ScanModal mode={scan} onClose={() => setScan(null)} onDone={(b) => { setScan(null); reload(); open(b.id) }} />}
    </div>
  )
}

function List({ title, items, onOpen }: { title: string; items: LiveBooking[]; onOpen: (id: number) => void }) {
  return (
    <div className="card card-tight">
      <div className="card-head"><h2>{title}</h2><span className="badge tone-gray">{items.length}</span></div>
      {items.length === 0 ? <Empty>Không có</Empty> : items.map((b) => (
        <button key={b.id} type="button" className="item" onClick={() => onOpen(b.id)}>
          <span><span className="strong">{b.resourceCode}</span> {b.customerName}<br /><span className="muted small">{b.code}, {b.maskedPhone}</span></span>
          <span style={{ textAlign: 'right' }}>{time(b.startAt)}–{time(b.endAt)}<br />{b.outstanding > 0 && b.status !== 'HELD' && <span className="badge tone-amber">nợ {money(b.outstanding)}</span>}</span>
        </button>
      ))}
    </div>
  )
}

function ResourceModal({ resource, frontDesk, onClose, onChanged, onOpen }: { resource: LiveResource; frontDesk: boolean; onClose: () => void; onChanged: () => void; onOpen: (id: number) => void }) {
  const { user } = useAuth()
  const { busy, run } = useAction()
  const act = async (path: string, done: string) => { if (await run(() => api.post(`/api/resources/${resource.id}/${path}`), done)) onChanged() }
  const canMaintain = user?.role !== 'RECEPTIONIST'
  return (
    <Modal title={`${resource.name} (${resource.code})`} onClose={onClose}>
      <div className="stack">
        <dl className="dl">
          <dt>Trạng thái</dt><dd>{LIVE_LABEL[resource.status]}</dd>
          <dt>Loại</dt><dd>{TYPE_LABEL[resource.type]}, tối đa {resource.capacity} người</dd>
          {resource.booking && <><dt>Đơn</dt><dd>{resource.booking.code}, {resource.booking.customerName}, {time(resource.booking.startAt)}–{time(resource.booking.endAt)}</dd></>}
        </dl>
        <div className="row">
          {resource.booking && frontDesk && <Button onClick={() => onOpen(resource.booking!.id)}>Mở đơn</Button>}
          {resource.status === 'CLEANING' && <Button busy={busy} onClick={() => act('cleaned', 'Đã ghi nhận dọn xong')}>Đã dọn xong</Button>}
          {canMaintain && (resource.status === 'MAINTENANCE'
            ? <Button kind="soft" busy={busy} onClick={() => act('reactivate', 'Đã mở lại vị trí')}>Mở lại</Button>
            : <Button kind="danger" busy={busy} onClick={() => act('maintenance', 'Đã chuyển bảo trì và báo khách bị ảnh hưởng')}>Chuyển bảo trì</Button>)}
        </div>
      </div>
    </Modal>
  )
}

function ScanModal({ mode, onClose, onDone }: { mode: 'in' | 'out'; onClose: () => void; onDone: (b: Booking) => void }) {
  const { busy, run } = useAction()
  const toast = useToast()
  const scan = (qrToken: string) => run(async () => {
    const booking = await api.post<Booking>(mode === 'in' ? '/api/check-ins' : '/api/check-outs', { qrToken })
    toast(mode === 'in' ? `${booking.code} đã check-in tại ${booking.resourceCode}` : `${booking.code} đã check-out`)
    onDone(booking)
  })
  return (
    <Modal title={mode === 'in' ? 'Check-in' : 'Check-out'} onClose={onClose}>
      <div className="stack">
        <QrInput onCode={scan} busy={busy} />
        <p className="small muted">Khách không có QR: vào Đơn đặt chỗ, tìm theo mã đơn hoặc số điện thoại. <Badge value="NORMAL" label="BK…" /></p>
      </div>
    </Modal>
  )
}
