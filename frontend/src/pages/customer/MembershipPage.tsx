import { useState } from 'react'
import { useNavigate } from 'react-router-dom'
import { api } from '../../lib/api'
import { useAuth } from '../../lib/auth'
import { duration, money, TYPE_LABEL } from '../../lib/format'
import type { MembershipPlan, Payment } from '../../lib/types'
import { Button, Empty, Loading, Modal, useLoad } from '../../lib/ui'
import { PaymentBox } from './PayPage'

export function MembershipPage() {
  const { user, reload: reloadUser } = useAuth()
  const navigate = useNavigate()
  const { data, error, reload } = useLoad(() => api.get<MembershipPlan[]>('/api/membership-plans'), [])
  const [buying, setBuying] = useState<MembershipPlan | null>(null)
  if (!data) return <div className="page"><Loading error={error} retry={reload} /></div>
  return (
    <div className="page stack">
      <div><h1>Gói thành viên</h1><p className="muted">Mua giờ trước với giá tốt hơn, trừ dần mỗi lần đặt chỗ.</p></div>
      {data.length === 0 && <Empty>Hiện chưa có gói nào đang bán.</Empty>}
      <div className="seat-list">
        {data.map((p) => (
          <div key={p.id} className="card stack">
            <h2>{p.name}</h2>
            <dl className="dl">
              <dt>Thời lượng</dt><dd>{duration(p.totalMinutes)}</dd>
              <dt>Hạn dùng</dt><dd>{p.validDays} ngày kể từ lúc trả tiền</dd>
              <dt>Dùng cho</dt><dd>{p.resourceTypes.map((t) => TYPE_LABEL[t]).join(', ')}</dd>
            </dl>
            <p className="timer" style={{ fontSize: '1.5rem' }}>{money(p.price)}</p>
            <Button onClick={() => (user?.type === 'CUSTOMER' ? setBuying(p) : navigate('/dang-nhap', { state: { from: '/goi-thanh-vien' } }))}>Mua gói</Button>
          </div>
        ))}
      </div>
      {buying && (
        <Modal title={buying.name} onClose={() => setBuying(null)}>
          <PaymentBox amount={buying.price} start={(method) => api.post<Payment>('/api/me/memberships', { planId: buying.id, method })} onPaid={() => { setBuying(null); void reloadUser(); navigate('/ho-so') }} />
        </Modal>
      )}
    </div>
  )
}
