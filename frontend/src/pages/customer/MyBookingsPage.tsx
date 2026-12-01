import { useState } from 'react'
import { useNavigate } from 'react-router-dom'
import { api } from '../../lib/api'
import { money, range, STATUS_LABEL } from '../../lib/format'
import type { BookingSummary, Page } from '../../lib/types'
import { Badge, Button, Empty, Loading, useLoad } from '../../lib/ui'

export function MyBookingsPage() {
  const navigate = useNavigate()
  const [status, setStatus] = useState('')
  const [page, setPage] = useState(0)
  const { data, error, reload } = useLoad(() => api.get<Page<BookingSummary>>('/api/me/bookings', { status, page, size: 10 }), [status, page])
  return (
    <div className="page stack">
      <div className="row between">
        <h1>Đơn của tôi</h1>
        <select aria-label="Lọc trạng thái" style={{ width: 220 }} value={status} onChange={(e) => { setStatus(e.target.value); setPage(0) }}>
          <option value="">Mọi trạng thái</option>
          {Object.entries(STATUS_LABEL).map(([v, l]) => <option key={v} value={v}>{l}</option>)}
        </select>
      </div>
      {!data ? <Loading error={error} retry={reload} /> : data.items.length === 0 ? <div className="card"><Empty>Chưa có đơn nào.</Empty></div> : (
        <div className="card card-tight">
          {data.items.map((b) => (
            <button key={b.id} type="button" className="item" onClick={() => navigate(`/don/${b.id}`)}>
              <span><span className="strong">{b.resourceCode}</span> <span className="muted">{b.code}</span><br />{range(b.startAt, b.endAt)}</span>
              <span style={{ textAlign: 'right' }}><Badge value={b.status} /><br />{money(b.totalAmount)}</span>
            </button>
          ))}
        </div>
      )}
      {data && data.totalPages > 1 && (
        <div className="row">
          <Button kind="ghost" disabled={page === 0} onClick={() => setPage(page - 1)}>Trang trước</Button>
          <span>Trang {page + 1}/{data.totalPages}</span>
          <Button kind="ghost" disabled={page + 1 >= data.totalPages} onClick={() => setPage(page + 1)}>Trang sau</Button>
        </div>
      )}
    </div>
  )
}
