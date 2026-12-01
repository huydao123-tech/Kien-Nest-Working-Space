import { useRef, useState } from 'react'
import { api } from '../../lib/api'
import type { ResourceType } from '../../lib/types'
import { Button, Empty, Loading, useAction, useLoad } from '../../lib/ui'
import { useBranch } from './branch'

interface Zone { id: number; branchId: number; name: string; floor: number }
interface Resource { id: number; code: string; name: string; type: ResourceType; capacity: number; status: string; zoneId: number | null; posX: number | null; posY: number | null }

/** FR-ADM-01: kéo thả vị trí trên sơ đồ; tọa độ là % chiều rộng / cao. Mũi tên bàn phím cũng di chuyển được. */
export function FloorEditorPage() {
  const { branch } = useBranch()
  const zones = useLoad(() => api.get<Zone[]>('/api/admin/zones'), [])
  const resources = useLoad(() => api.get<Resource[]>('/api/admin/resources'), [])
  const [moved, setMoved] = useState<Record<number, { x: number; y: number }>>({})
  const { busy, run } = useAction()

  if (!zones.data || !resources.data) return <Loading error={zones.error ?? resources.error} />
  const mine = zones.data.filter((z) => z.branchId === branch.id)
  const changed = Object.keys(moved).length

  const save = async () => {
    const ok = await run(async () => {
      for (const [id, pos] of Object.entries(moved)) {
        const r = resources.data!.find((x) => x.id === Number(id))!
        await api.put(`/api/admin/resources/${id}`, { code: r.code, name: r.name, type: r.type, capacity: r.capacity, status: null, zoneId: r.zoneId, posX: pos.x, posY: pos.y, amenities: null })
      }
    }, 'Đã lưu sơ đồ')
    if (ok) { setMoved({}); resources.reload() }
  }

  return (
    <div className="stack">
      <div className="row between">
        <h1>Sơ đồ mặt bằng</h1>
        <div className="row"><Button kind="ghost" disabled={!changed} onClick={() => setMoved({})}>Bỏ thay đổi</Button><Button disabled={!changed} busy={busy} onClick={save}>Lưu {changed > 0 && `${changed} vị trí`}</Button></div>
      </div>
      <p className="muted">Kéo vị trí tới chỗ mới rồi bấm Lưu. Thêm hoặc xóa vị trí ở mục Danh mục.</p>
      {mine.length === 0 && <div className="card"><Empty>Chi nhánh chưa có khu vực nào.</Empty></div>}
      {mine.map((z) => (
        <div key={z.id} className="stack-sm">
          <h2>{z.name}, tầng {z.floor}</h2>
          <ZoneBoard resources={resources.data!.filter((r) => r.zoneId === z.id && r.status !== 'INACTIVE')} moved={moved} onMove={(id, x, y) => setMoved((m) => ({ ...m, [id]: { x, y } }))} />
        </div>
      ))}
    </div>
  )
}

const clamp = (n: number) => Math.min(96, Math.max(4, Math.round(n)))

function ZoneBoard({ resources, moved, onMove }: { resources: Resource[]; moved: Record<number, { x: number; y: number }>; onMove: (id: number, x: number, y: number) => void }) {
  const board = useRef<HTMLDivElement>(null)
  const [dragging, setDragging] = useState<number | null>(null)
  const position = (r: Resource, i: number) => moved[r.id] ?? { x: r.posX ?? 8 + (i % 8) * 12, y: r.posY ?? 90 }
  return (
    <div className="plan" ref={board}>
      {resources.map((r, i) => {
        const p = position(r, i)
        return (
          <button
            key={r.id}
            type="button"
            aria-label={`${r.code}, kéo hoặc dùng phím mũi tên để di chuyển`}
            className={`plan-seat ${moved[r.id] ? 's-HELD' : 's-AVAILABLE'}`}
            style={{ left: `${p.x}%`, top: `${p.y}%`, cursor: 'grab' }}
            onPointerDown={(e) => { e.currentTarget.setPointerCapture(e.pointerId); setDragging(r.id) }}
            onPointerMove={(e) => {
              if (dragging !== r.id || !board.current) return
              const box = board.current.getBoundingClientRect()
              onMove(r.id, clamp(((e.clientX - box.left) / box.width) * 100), clamp(((e.clientY - box.top) / box.height) * 100))
            }}
            onPointerUp={() => setDragging(null)}
            onKeyDown={(e) => {
              const step = { ArrowLeft: [-1, 0], ArrowRight: [1, 0], ArrowUp: [0, -1], ArrowDown: [0, 1] }[e.key]
              if (!step) return
              e.preventDefault()
              onMove(r.id, clamp(p.x + step[0]), clamp(p.y + step[1]))
            }}
          >
            {r.code}
          </button>
        )
      })}
    </div>
  )
}
