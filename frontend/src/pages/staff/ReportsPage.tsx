import { useState } from 'react'
import { api } from '../../lib/api'
import { CATEGORY_LABEL, CHARGE_LABEL, date, isoDate, money, RESOURCE_TYPES, TYPE_LABEL } from '../../lib/format'
import type { ResourceType } from '../../lib/types'
import { Button, Empty, Field, Loading, useAction, useLoad } from '../../lib/ui'
import { useBranch } from './branch'

interface Rate { label: string; usedMinutes: number; availableMinutes: number; rate: number }
interface Occupancy { usedMinutes: number; availableMinutes: number; rate: number; byType: Rate[]; byDate: Rate[]; heatmap: { dayOfWeek: number; hour: number; rate: number; usedMinutes: number }[] }
interface Amount { label: string; amount: number }
interface Revenue { bySource: Amount[]; gross: number; voucherDiscount: number; membershipDeduction: number; refunds: number; membershipSales: number; compensationVouchers: number; collected: number; net: number; byDate: Amount[] }
interface Operations { bookings: number; walkIns: number; walkInRate: number; noShows: number; noShowRate: number; overstays: number; cancelled: number; tickets: number; resolvedTickets: number; averageResolutionMinutes: number | null; ticketsByCategory: Amount[] }
interface Promotions { vouchers: { code: string; name: string; redemptions: number; discount: number }[]; memberships: { planName: string; passesSold: number; minutesUsed: number }[] }

const percent = (rate: number) => `${(rate * 100).toLocaleString('vi-VN', { maximumFractionDigits: 1 })}%`
const DAYS = ['', 'Thứ 2', 'Thứ 3', 'Thứ 4', 'Thứ 5', 'Thứ 6', 'Thứ 7', 'CN']

/** UC22: báo cáo. Xuất Excel từ backend; PDF dùng chức năng in của trình duyệt. */
export function ReportsPage() {
  const { branch } = useBranch()
  const today = new Date()
  const [from, setFrom] = useState(isoDate(new Date(today.getFullYear(), today.getMonth(), 1)))
  const [to, setTo] = useState(isoDate(today))
  const [type, setType] = useState<ResourceType | ''>('')
  const query = { branchId: branch.id, from, to }
  const deps = [branch.id, from, to]
  const occupancy = useLoad(() => api.get<Occupancy>('/api/reports/occupancy', { ...query, type }), [...deps, type])
  const revenue = useLoad(() => api.get<Revenue>('/api/reports/revenue', query), deps)
  const operations = useLoad(() => api.get<Operations>('/api/reports/operations', query), deps)
  const promotions = useLoad(() => api.get<Promotions>('/api/reports/promotions', query), deps)
  const { busy, run } = useAction()

  const download = () => run(async () => {
    const url = URL.createObjectURL(await api.blob('/api/reports/export', query))
    const link = document.createElement('a')
    link.href = url
    link.download = `bao-cao-${from}-${to}.xlsx`
    link.click()
    URL.revokeObjectURL(url)
  })

  return (
    <div className="stack">
      <div className="row between">
        <h1>Báo cáo {branch.name}</h1>
        <div className="row no-print"><Button kind="ghost" busy={busy} onClick={download}>Xuất Excel</Button><Button kind="ghost" onClick={() => window.print()}>In / lưu PDF</Button></div>
      </div>
      <div className="card grid-form no-print">
        <Field label="Từ ngày"><input type="date" value={from} max={to} onChange={(e) => e.target.value && setFrom(e.target.value)} /></Field>
        <Field label="Đến ngày"><input type="date" value={to} min={from} onChange={(e) => e.target.value && setTo(e.target.value)} /></Field>
        <Field label="Loại chỗ (lấp đầy)"><select value={type} onChange={(e) => setType(e.target.value as ResourceType | '')}><option value="">Mọi loại</option>{RESOURCE_TYPES.map((t) => <option key={t} value={t}>{TYPE_LABEL[t]}</option>)}</select></Field>
      </div>
      <p className="muted">{date(from)} đến {date(to)}</p>

      <section className="card stack">
        <h2>Tỷ lệ lấp đầy</h2>
        {!occupancy.data ? <Loading error={occupancy.error} /> : <OccupancyView data={occupancy.data} />}
      </section>
      <section className="card stack">
        <h2>Doanh thu</h2>
        {!revenue.data ? <Loading error={revenue.error} /> : <RevenueView data={revenue.data} />}
      </section>
      <section className="card stack">
        <h2>Vận hành</h2>
        {!operations.data ? <Loading error={operations.error} /> : <OperationsView data={operations.data} />}
      </section>
      <section className="card stack">
        <h2>Khuyến mãi và gói thành viên</h2>
        {!promotions.data ? <Loading error={promotions.error} /> : <PromotionsView data={promotions.data} />}
      </section>
    </div>
  )
}

function Bars({ rows, text }: { rows: { label: string; value: number; max: number }[]; text: (v: number) => string }) {
  return (
    <div className="bars">
      {rows.map((r) => (
        <div key={r.label} className="bar"><span>{r.label}</span><div className="bar-track"><div className="bar-fill" style={{ width: `${r.max ? Math.min(100, (r.value / r.max) * 100) : 0}%` }} /></div><span className="num">{text(r.value)}</span></div>
      ))}
    </div>
  )
}

function OccupancyView({ data }: { data: Occupancy }) {
  const hours = [...new Set(data.heatmap.map((c) => c.hour))].sort((a, b) => a - b)
  const top = Math.max(0.01, ...data.heatmap.map((c) => c.rate))
  const cell = (day: number, hour: number) => data.heatmap.find((c) => c.dayOfWeek === day && c.hour === hour)
  return (
    <>
      <div className="stats"><div className="stat"><b>{percent(data.rate)}</b>Lấp đầy chung</div><div className="stat"><b>{Math.round(data.usedMinutes / 60).toLocaleString('vi-VN')}</b>Giờ đã sử dụng</div><div className="stat"><b>{Math.round(data.availableMinutes / 60).toLocaleString('vi-VN')}</b>Giờ khả dụng</div></div>
      <Bars rows={data.byType.map((r) => ({ label: TYPE_LABEL[r.label as ResourceType] ?? r.label, value: r.rate, max: 1 }))} text={percent} />
      <h3>Theo thứ và giờ trong ngày</h3>
      <div className="scroll-x">
        <div className="heat" style={{ gridTemplateColumns: `60px repeat(${hours.length}, 1fr)` }}>
          <span />
          {hours.map((h) => <div key={h} className="muted">{h}h</div>)}
          {[1, 2, 3, 4, 5, 6, 7].map((day) => (
            <div key={day} style={{ display: 'contents' }}>
              <span className="muted" style={{ alignSelf: 'center' }}>{DAYS[day]}</span>
              {hours.map((h) => {
                const rate = cell(day, h)?.rate ?? 0
                const depth = rate / top
                return <div key={h} title={`${DAYS[day]} ${h}h: ${percent(rate)}`} style={{ background: `color-mix(in srgb, var(--brand) ${Math.round(depth * 100)}%, var(--gray-soft))`, color: depth > 0.5 ? '#fff' : 'var(--ink-2)' }}>{Math.round(rate * 100)}</div>
              })}
            </div>
          ))}
        </div>
      </div>
      <p className="small muted">Số trong ô là phần trăm.</p>
    </>
  )
}

function RevenueView({ data }: { data: Revenue }) {
  const top = Math.max(1, ...data.bySource.map((r) => r.amount))
  const topDay = Math.max(1, ...data.byDate.map((r) => r.amount))
  return (
    <>
      <div className="stats"><div className="stat"><b>{money(data.net)}</b>Doanh thu thuần</div><div className="stat"><b>{money(data.gross)}</b>Tổng phải thu</div><div className="stat"><b>{money(data.collected)}</b>Tiền thực thu</div></div>
      {data.bySource.length === 0 ? <Empty>Chưa có doanh thu trong khoảng này.</Empty> : <Bars rows={data.bySource.map((r) => ({ label: CHARGE_LABEL[r.label] ?? r.label, value: r.amount, max: top }))} text={money} />}
      <table><tbody>
        <tr><td>Bán gói thành viên (mọi chi nhánh)</td><td className="num">{money(data.membershipSales)}</td></tr>
        <tr><td>Giảm giá voucher</td><td className="num">−{money(data.voucherDiscount)}</td></tr>
        <tr><td>Khấu trừ giờ gói thành viên</td><td className="num">−{money(data.membershipDeduction)}</td></tr>
        <tr><td>Hoàn tiền</td><td className="num">−{money(data.refunds)}</td></tr>
        <tr><td>Voucher đền bù đã phát (không trừ vào doanh thu)</td><td className="num">{money(data.compensationVouchers)}</td></tr>
      </tbody></table>
      <h3>Theo ngày sử dụng</h3>
      <div className="cols">{data.byDate.map((r) => <div key={r.label} title={`${date(r.label)}: ${money(r.amount)}`} style={{ height: `${(r.amount / topDay) * 100}%` }} />)}</div>
    </>
  )
}

function OperationsView({ data }: { data: Operations }) {
  return (
    <>
      <div className="stats">
        <div className="stat"><b>{data.bookings}</b>Đơn</div>
        <div className="stat"><b>{data.walkIns}</b>Tạo tại quầy ({percent(data.walkInRate)})</div>
        <div className="stat"><b>{data.noShows}</b>Không đến ({percent(data.noShowRate)})</div>
        <div className="stat"><b>{data.overstays}</b>Quá giờ</div>
        <div className="stat"><b>{data.cancelled}</b>Đã hủy</div>
        <div className="stat"><b>{data.resolvedTickets}/{data.tickets}</b>Sự cố đã xử lý</div>
        <div className="stat"><b>{data.averageResolutionMinutes === null ? '–' : `${Math.round(data.averageResolutionMinutes)} phút`}</b>Xử lý trung bình</div>
      </div>
      {data.ticketsByCategory.length > 0 && <Bars rows={data.ticketsByCategory.map((r) => ({ label: CATEGORY_LABEL[r.label], value: r.amount, max: data.tickets }))} text={String} />}
    </>
  )
}

function PromotionsView({ data }: { data: Promotions }) {
  if (data.vouchers.length === 0 && data.memberships.length === 0) return <Empty>Chưa có voucher hay gói nào được dùng.</Empty>
  return (
    <>
      {data.vouchers.length > 0 && <table><thead><tr><th>Voucher</th><th>Tên</th><th className="num">Lượt dùng</th><th className="num">Tổng giảm</th></tr></thead><tbody>{data.vouchers.map((v) => <tr key={v.code}><td className="strong">{v.code}</td><td>{v.name}</td><td className="num">{v.redemptions}</td><td className="num">{money(v.discount)}</td></tr>)}</tbody></table>}
      {data.memberships.length > 0 && <table><thead><tr><th>Gói thành viên</th><th className="num">Đã bán</th><th className="num">Giờ đã dùng</th></tr></thead><tbody>{data.memberships.map((m) => <tr key={m.planName}><td>{m.planName}</td><td className="num">{m.passesSold}</td><td className="num">{(m.minutesUsed / 60).toLocaleString('vi-VN')}</td></tr>)}</tbody></table>}
    </>
  )
}
