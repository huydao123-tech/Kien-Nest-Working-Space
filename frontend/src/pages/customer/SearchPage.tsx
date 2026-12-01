import { useEffect, useMemo, useState } from 'react'
import { useNavigate } from 'react-router-dom'
import { api } from '../../lib/api'
import { addMinutes, duration, isoDate, minutesBetween, money, range, RESOURCE_TYPES, SLOT_LABEL, time, TYPE_LABEL } from '../../lib/format'
import type { Amenity, AvailableResource, Branch, FloorPlan, ResourceType, SlotStatus, Suggestions } from '../../lib/types'
import { Button, Empty, errorText, Field, Loading, useLoad } from '../../lib/ui'
import { HoldModal, type HoldTarget } from './HoldModal'

/** Các mốc 30 phút trong ngày (không còn giới hạn giờ mở cửa). */
export function timeSlots(_open?: string, _close?: string) {
  const slots: string[] = []
  for (let m = 0; m < 24 * 60; m += 30) {
    slots.push(`${String(Math.floor(m / 60)).padStart(2, '0')}:${String(m % 60).padStart(2, '0')}`)
  }
  return slots
}

const DURATIONS = [60, 90, 120, 150, 180, 240, 300, 360, 480]

function defaultStart(branch: Branch) {
  const next = new Date(Math.ceil((Date.now() + 15 * 60_000) / 1_800_000) * 1_800_000)
  const at = `${String(next.getHours()).padStart(2, '0')}:${String(next.getMinutes()).padStart(2, '0')}`
  const slots = timeSlots(branch.openTime, branch.closeTime)
  const lastStart = slots[Math.max(0, slots.length - 5)]
  if (at > lastStart) {
    next.setDate(next.getDate() + 1)
    return { day: isoDate(next), at: slots.includes('09:00') ? '09:00' : slots[0] }
  }
  return { day: isoDate(next), at: at < slots[0] ? slots[0] : at }
}

interface Criteria { branchId: number; type: ResourceType; startAt: string; endAt: string; partySize: number; amenities: string[] }

export function SearchPage() {
  const { data: branches, error, reload } = useLoad(() => api.get<Branch[]>('/api/branches'), [])
  if (!branches) return <Loading error={error} retry={reload} />
  if (branches.length === 0) return <Empty>Chưa có chi nhánh nào mở cửa.</Empty>
  return <Search branches={branches} />
}

function Search({ branches }: { branches: Branch[] }) {
  const navigate = useNavigate()
  const [branchId, setBranchId] = useState(branches[0].id)
  const branch = branches.find((b) => b.id === branchId) ?? branches[0]
  const initial = useMemo(() => defaultStart(branches[0]), [branches])
  const [type, setType] = useState<ResourceType>('HOT_DESK')
  const [day, setDay] = useState(initial.day)
  const [at, setAt] = useState(initial.at)
  const [minutes, setMinutes] = useState(120)
  const [partySize, setPartySize] = useState(1)
  const [amenities, setAmenities] = useState<string[]>([])
  const [criteria, setCriteria] = useState<Criteria | null>(null)
  const [tab, setTab] = useState<'list' | 'plan'>('list')
  const [target, setTarget] = useState<HoldTarget | null>(null)
  const { data: catalog } = useLoad(() => api.get<Amenity[]>('/api/amenities'), [])

  const slots = timeSlots(branch.openTime, branch.closeTime)

  function submit(start = `${day}T${at}:00`, length = minutes, kind = type) {
    setCriteria({ branchId, type: kind, startAt: start, endAt: addMinutes(start, length), partySize, amenities })
  }

  const toggle = (code: string) => setAmenities((all) => (all.includes(code) ? all.filter((c) => c !== code) : [...all, code]))

  return (
    <>
      <section className="search-band">
        <div className="page" style={{ padding: '0 20px' }}>
          <h1>Chỗ làm việc theo giờ, đặt là có ngay</h1>
          <p>Chọn giờ và loại chỗ, hệ thống chỉ hiện những chỗ còn trống.</p>
        </div>
      </section>
      <div className="page" style={{ paddingTop: 0 }}>
        <form className="card search-card stack" onSubmit={(e) => { e.preventDefault(); submit() }}>
          <div className="grid-form">
            <Field label="Chi nhánh">
              <select value={branchId} onChange={(e) => setBranchId(Number(e.target.value))}>
                {branches.map((b) => <option key={b.id} value={b.id}>{b.name}</option>)}
              </select>
            </Field>
            <Field label="Loại chỗ">
              <select value={type} onChange={(e) => setType(e.target.value as ResourceType)}>
                {RESOURCE_TYPES.map((t) => <option key={t} value={t}>{TYPE_LABEL[t]}</option>)}
              </select>
            </Field>
            <Field label="Ngày"><input type="date" required min={isoDate(new Date())} value={day} onChange={(e) => setDay(e.target.value)} /></Field>
            <Field label="Bắt đầu">
              <select value={at} onChange={(e) => setAt(e.target.value)}>{slots.map((s) => <option key={s}>{s}</option>)}</select>
            </Field>
            <Field label="Thời lượng">
              <select value={minutes} onChange={(e) => setMinutes(Number(e.target.value))}>{DURATIONS.map((m) => <option key={m} value={m}>{duration(m)}</option>)}</select>
            </Field>
            <Field label="Số người"><input type="number" min={1} max={200} value={partySize} onChange={(e) => setPartySize(Math.max(1, Number(e.target.value)))} /></Field>
            <Button type="submit">Tìm chỗ trống</Button>
          </div>
          <div className="row between">
            <div className="chips">
              {catalog?.map((a) => (
                <button key={a.code} type="button" aria-pressed={amenities.includes(a.code)} className={`chip ${amenities.includes(a.code) ? 'on' : ''}`} onClick={() => toggle(a.code)}>{a.name}</button>
              ))}
            </div>
            <span className="small muted">Mở cửa cả ngày, {branch.address}</span>
          </div>
        </form>

        {criteria && (
          <section className="stack" style={{ marginTop: 22 }}>
            <div className="row between">
              <h2>{TYPE_LABEL[criteria.type]}, {range(criteria.startAt, criteria.endAt)}</h2>
              {criteria.type === 'HOT_DESK' && (
                <Button kind="soft" onClick={() => setTarget({ auto: true, ...criteria })}>Chọn chỗ giúp tôi</Button>
              )}
            </div>
            <div className="tabs" role="tablist">
              <button type="button" role="tab" aria-selected={tab === 'list'} className={`tab ${tab === 'list' ? 'on' : ''}`} onClick={() => setTab('list')}>Chỗ còn trống</button>
              <button type="button" role="tab" aria-selected={tab === 'plan'} className={`tab ${tab === 'plan' ? 'on' : ''}`} onClick={() => setTab('plan')}>Sơ đồ mặt bằng</button>
            </div>
            {tab === 'list'
              ? <FreeList criteria={criteria} onPick={(r) => setTarget({ auto: false, resource: r, ...criteria })} onSuggest={(start, kind) => { setType(kind); setDay(start.slice(0, 10)); setAt(time(start)); submit(start, minutesBetween(criteria.startAt, criteria.endAt), kind) }} />
              : <Plan criteria={criteria} onPick={(r) => setTarget({ auto: false, resource: r, ...criteria })} />}
          </section>
        )}
      </div>
      {target && <HoldModal target={target} onClose={() => setTarget(null)} onHeld={(b) => navigate(b.status === 'HELD' ? `/thanh-toan/${b.id}` : `/don/${b.id}`)} />}
    </>
  )
}

const asQuery = (c: Criteria) => ({ branchId: c.branchId, type: c.type, startAt: c.startAt, endAt: c.endAt, partySize: c.partySize, amenities: c.amenities })

function FreeList({ criteria, onPick, onSuggest }: { criteria: Criteria; onPick: (r: AvailableResource) => void; onSuggest: (startAt: string, type: ResourceType) => void }) {
  const { data, error, reload } = useLoad(() => api.get<AvailableResource[]>('/api/availability', asQuery(criteria)), [criteria])
  if (!data || error) return <Loading error={error} retry={reload} />
  if (data.length === 0) return <SuggestionList criteria={criteria} onPick={onPick} onSuggest={onSuggest} />
  return <div className="seat-list">{data.map((r) => <Seat key={r.resourceId} r={r} onPick={onPick} />)}</div>
}

function Seat({ r, onPick }: { r: AvailableResource; onPick: (r: AvailableResource) => void }) {
  return (
    <button type="button" className="seat" onClick={() => onPick(r)}>
      <span className="row between"><span className="strong">{r.name}</span><span className="badge tone-gray">{r.code}</span></span>
      <span className="small muted">{TYPE_LABEL[r.type]}, {r.zoneName}, tầng {r.floor}. Tối đa {r.capacity} người</span>
      <span className="chips">{r.amenities.map((a) => <span key={a.code} className="chip chip-static">{a.name}{a.quantity > 1 ? ` ×${a.quantity}` : ''}</span>)}</span>
      <span className="price">{money(r.quote.total.amount)}</span>
    </button>
  )
}

function SuggestionList({ criteria, onPick, onSuggest }: { criteria: Criteria; onPick: (r: AvailableResource) => void; onSuggest: (startAt: string, type: ResourceType) => void }) {
  const { data, error } = useLoad(() => api.get<Suggestions>('/api/availability/suggestions', { branchId: criteria.branchId, type: criteria.type, startAt: criteria.startAt, endAt: criteria.endAt, partySize: criteria.partySize }), [criteria])
  if (!data) return <Loading error={error} />
  return (
    <div className="stack">
      <p className="note">Khung giờ này đã hết chỗ phù hợp. Bạn có thể chọn một trong các gợi ý dưới đây.</p>
      {data.nearbySlots.length > 0 && (
        <div className="stack-sm">
          <h3>Khung giờ gần nhất còn chỗ</h3>
          <div className="chips">
            {data.nearbySlots.map((s) => (
              <button key={s.startAt} type="button" className="chip" onClick={() => onSuggest(s.startAt, criteria.type)}>
                {time(s.startAt)}–{time(s.endAt)}, còn {s.freeCount} chỗ, {money(s.quote.total.amount)}
              </button>
            ))}
          </div>
        </div>
      )}
      {data.otherTypes.length > 0 && (
        <div className="stack-sm">
          <h3>Loại chỗ khác còn trống đúng giờ này</h3>
          <div className="seat-list">{data.otherTypes.map((r) => <Seat key={r.resourceId} r={r} onPick={onPick} />)}</div>
        </div>
      )}
      {data.nearbySlots.length === 0 && data.otherTypes.length === 0 && <Empty>Không còn gợi ý nào. Hãy thử ngày khác.</Empty>}
    </div>
  )
}

const SLOTS: SlotStatus[] = ['AVAILABLE', 'HELD', 'BOOKED', 'MAINTENANCE']

function Plan({ criteria, onPick }: { criteria: Criteria; onPick: (r: AvailableResource) => void }) {
  const [data, setData] = useState<{ plan: FloorPlan; free: AvailableResource[] } | null>(null)
  const [error, setError] = useState<string | null>(null)
  useEffect(() => {
    let alive = true
    Promise.all([
      api.get<FloorPlan>(`/api/branches/${criteria.branchId}/floor-plan`, { startAt: criteria.startAt, endAt: criteria.endAt }),
      api.get<AvailableResource[]>('/api/availability', asQuery(criteria)),
    ]).then(([plan, free]) => { if (alive) setData({ plan, free }) }, (e) => { if (alive) setError(errorText(e)) })
    return () => { alive = false }
  }, [criteria])
  if (!data) return <Loading error={error} />
  const freeById = new Map(data.free.map((r) => [r.resourceId, r]))
  return (
    <div className="stack">
      <div className="legend">{SLOTS.map((s) => <span key={s}><i className={`s-${s}`} />{SLOT_LABEL[s]}</span>)}</div>
      <p className="small muted">Bấm vào chỗ đang trống, đúng loại và bộ lọc để đặt.</p>
      {data.plan.zones.map((z) => (
        <div key={z.zoneId} className="stack-sm">
          <h3>{z.name}, tầng {z.floor}</h3>
          <div className="plan">
            {z.resources.map((r, i) => {
              const free = freeById.get(r.resourceId)
              return (
                <button key={r.resourceId} type="button" disabled={!free} className={`plan-seat s-${r.status}`} style={{ left: `${r.posX ?? 8 + (i % 8) * 12}%`, top: `${r.posY ?? 90}%`, opacity: r.type === criteria.type ? 1 : 0.45 }} onClick={() => free && onPick(free)}>
                  {r.code}<small>{SLOT_LABEL[r.status]}</small>
                </button>
              )
            })}
          </div>
        </div>
      ))}
    </div>
  )
}
