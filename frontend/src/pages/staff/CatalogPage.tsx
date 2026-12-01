import { useState } from 'react'
import { api } from '../../lib/api'
import { useAuth } from '../../lib/auth'
import { CHANNEL_LABEL, date, dateTime, duration, money, ROLE_LABEL, RESOURCE_TYPES, TYPE_LABEL } from '../../lib/format'
import type { MembershipPlan, ResourceType, StaffRole } from '../../lib/types'
import { Badge, Button, Empty, Field, Loading, Modal, useAction, useLoad } from '../../lib/ui'

type Row = Record<string, unknown> & { id: number }
type Option = { value: string; label: string }
interface FieldDef {
  key: string
  label: string
  type?: 'text' | 'number' | 'date' | 'datetime' | 'time' | 'select' | 'checkbox' | 'types' | 'password' | 'amenities'
  options?: Option[]
  /** Danh sách lấy từ bản ghi khác, ví dụ chi nhánh. */
  source?: { path: string; label: (r: Row) => string }
  required?: boolean
  hint?: string
  initial?: unknown
  /** Giá trị ô nhập khác tên trường trong dữ liệu trả về (ví dụ phút ↔ giờ). */
  read?: (r: Row) => unknown
  write?: (v: unknown) => unknown
}
interface Entity {
  key: string
  label: string
  path: string
  columns: { label: string; value: (r: Row) => React.ReactNode; num?: boolean }[]
  fields: FieldDef[]
  view: StaffRole[]
  create: StaffRole[]
  remove: StaffRole[]
}

const ALL: StaffRole[] = ['ADMIN', 'MANAGER', 'RECEPTIONIST']
const MANAGERS: StaffRole[] = ['ADMIN', 'MANAGER']
const str = (v: unknown) => (v === null || v === undefined ? '' : String(v))
const typeOptions = RESOURCE_TYPES.map((t) => ({ value: t, label: TYPE_LABEL[t] }))
const status = (...pairs: [string, string][]): Option[] => pairs.map(([value, label]) => ({ value, label }))
const ACTIVE = status(['ACTIVE', 'Đang dùng'], ['INACTIVE', 'Ngưng'])
const DAY_TYPE = status(['WEEKDAY', 'Ngày thường'], ['WEEKEND', 'Cuối tuần'], ['HOLIDAY', 'Ngày lễ'])
const branchField: FieldDef = { key: 'branchId', label: 'Chi nhánh', type: 'select', required: true, source: { path: '/api/admin/branches', label: (r) => str(r.name) } }
const minutesToTime = (m: unknown) => { const n = Number(m); return n >= 1440 ? '24:00' : `${String(Math.floor(n / 60)).padStart(2, '0')}:${String(n % 60).padStart(2, '0')}` }
const timeOptions: Option[] = Array.from({ length: 49 }, (_, i) => ({ value: String(i * 30), label: minutesToTime(i * 30) }))
const label = (options: Option[], v: unknown) => options.find((o) => o.value === v)?.label ?? str(v)

const ENTITIES: Entity[] = [
  {
    key: 'resources', label: 'Vị trí', path: '/api/admin/resources', view: ALL, create: MANAGERS, remove: MANAGERS,
    columns: [{ label: 'Mã', value: (r) => <b>{str(r.code)}</b> }, { label: 'Tên', value: (r) => str(r.name) }, { label: 'Loại', value: (r) => TYPE_LABEL[r.type as ResourceType] }, { label: 'Sức chứa', value: (r) => str(r.capacity), num: true }, { label: 'Trạng thái', value: (r) => <Badge value={str(r.status)} label={label(status(['ACTIVE', 'Đang khai thác'], ['MAINTENANCE', 'Bảo trì'], ['INACTIVE', 'Ngưng']), r.status)} /> }],
    fields: [{ key: 'code', label: 'Mã', required: true }, { key: 'name', label: 'Tên', required: true }, { key: 'type', label: 'Loại', type: 'select', options: typeOptions, required: true }, { key: 'capacity', label: 'Sức chứa', type: 'number', required: true, initial: 1 }, { key: 'status', label: 'Trạng thái', type: 'select', options: status(['ACTIVE', 'Đang khai thác'], ['MAINTENANCE', 'Bảo trì'], ['INACTIVE', 'Ngưng khai thác']), initial: 'ACTIVE' }, { key: 'zoneId', label: 'Khu vực', type: 'select', required: true, source: { path: '/api/admin/zones', label: (r) => str(r.name) } }, { key: 'posX', label: 'Tọa độ ngang (%)', type: 'number' }, { key: 'posY', label: 'Tọa độ dọc (%)', type: 'number' }, { key: 'amenities', label: 'Tiện ích', type: 'amenities', initial: [] }],
  },
  {
    key: 'price-rules', label: 'Bảng giá', path: '/api/admin/price-rules', view: ALL, create: MANAGERS, remove: MANAGERS,
    columns: [{ label: 'Loại chỗ', value: (r) => TYPE_LABEL[r.type as ResourceType] }, { label: 'Ngày', value: (r) => label(DAY_TYPE, r.dayType) }, { label: 'Khung giờ', value: (r) => `${minutesToTime(r.startMinute)}–${minutesToTime(r.endMinute)}` }, { label: 'Giá / 30 phút', value: (r) => money(Number(r.pricePerBlock)), num: true }, { label: 'Tên', value: (r) => str(r.label) }, { label: 'Hiệu lực', value: (r) => `${str(r.effectiveFrom) <= '2000-01-01' ? 'Luôn' : `Từ ${date(str(r.effectiveFrom))}`}${r.effectiveTo ? ` đến ${date(str(r.effectiveTo))}` : ''}` }],
    fields: [{ key: 'type', label: 'Loại chỗ', type: 'select', options: typeOptions, required: true }, { key: 'dayType', label: 'Ngày', type: 'select', options: DAY_TYPE, required: true, initial: 'WEEKDAY' }, { key: 'startMinute', label: 'Từ', type: 'select', options: timeOptions.slice(0, -1), required: true, initial: '540', write: Number }, { key: 'endMinute', label: 'Đến', type: 'select', options: timeOptions.slice(1), required: true, initial: '1080', write: Number }, { key: 'pricePerBlock', label: 'Giá mỗi 30 phút (VND)', type: 'number', required: true }, { key: 'label', label: 'Tên', required: true }, { key: 'effectiveFrom', label: 'Áp dụng từ', type: 'date', hint: 'Bỏ trống = luôn áp dụng', read: (r) => (str(r.effectiveFrom) <= '2000-01-01' ? '' : r.effectiveFrom) }, { key: 'effectiveTo', label: 'Đến hết', type: 'date', hint: 'Bỏ trống = không hết hạn' }],
  },
  {
    key: 'holidays', label: 'Ngày lễ', path: '/api/admin/holidays', view: ALL, create: MANAGERS, remove: MANAGERS,
    columns: [{ label: 'Ngày', value: (r) => date(str(r.date)) }, { label: 'Tên', value: (r) => str(r.name) }],
    fields: [{ key: 'date', label: 'Ngày', type: 'date', required: true }, { key: 'name', label: 'Tên', required: true }],
  },
  {
    key: 'vouchers', label: 'Voucher', path: '/api/admin/vouchers', view: ALL, create: MANAGERS, remove: MANAGERS,
    columns: [{ label: 'Mã', value: (r) => <b>{str(r.code)}</b> }, { label: 'Tên', value: (r) => str(r.name) }, { label: 'Giảm', value: (r) => (r.discountType === 'PERCENT' ? `${r.discountValue}%` : r.discountType === 'AMOUNT' ? money(Number(r.discountValue)) : `${r.discountValue} phút`), num: true }, { label: 'Đã dùng', value: (r) => `${r.usedCount}${r.totalLimit ? `/${r.totalLimit}` : ''}`, num: true }, { label: 'Hạn', value: (r) => dateTime(str(r.validTo)) }, { label: 'Trạng thái', value: (r) => <Badge value={str(r.status)} label={r.status === 'ACTIVE' ? 'Đang chạy' : 'Tạm dừng'} /> }],
    fields: [{ key: 'code', label: 'Mã', required: true }, { key: 'name', label: 'Tên', required: true }, { key: 'discountType', label: 'Kiểu giảm', type: 'select', options: status(['PERCENT', 'Phần trăm'], ['AMOUNT', 'Số tiền'], ['FREE_MINUTES', 'Phút miễn phí']), required: true, initial: 'PERCENT' }, { key: 'discountValue', label: 'Giá trị', type: 'number', required: true }, { key: 'minOrderAmount', label: 'Đơn tối thiểu (VND)', type: 'number', initial: 0, required: true }, { key: 'maxDiscountAmount', label: 'Giảm tối đa (VND)', type: 'number', hint: 'Bỏ trống = không giới hạn' }, { key: 'validFrom', label: 'Từ', type: 'datetime', required: true }, { key: 'validTo', label: 'Đến', type: 'datetime', required: true }, { key: 'totalLimit', label: 'Tổng lượt', type: 'number', hint: 'Bỏ trống = không giới hạn' }, { key: 'perCustomerLimit', label: 'Lượt mỗi khách', type: 'number', initial: 1, required: true }, { key: 'status', label: 'Trạng thái', type: 'select', options: status(['ACTIVE', 'Đang chạy'], ['PAUSED', 'Tạm dừng']), initial: 'ACTIVE' }, { key: 'resourceTypes', label: 'Áp dụng cho (bỏ trống = mọi loại)', type: 'types', initial: [] }],
  },
  {
    key: 'plans', label: 'Gói thành viên', path: '/api/admin/membership-plans', view: ALL, create: MANAGERS, remove: MANAGERS,
    columns: [{ label: 'Tên', value: (r) => str(r.name) }, { label: 'Thời lượng', value: (r) => duration(Number(r.totalMinutes)) }, { label: 'Hạn', value: (r) => `${r.validDays} ngày` }, { label: 'Giá', value: (r) => money(Number(r.price)), num: true }, { label: 'Trạng thái', value: (r) => <Badge value={str(r.status)} label={r.status === 'ACTIVE' ? 'Đang bán' : 'Ngưng bán'} /> }],
    fields: [{ key: 'name', label: 'Tên', required: true }, { key: 'totalMinutes', label: 'Số phút', type: 'number', required: true }, { key: 'validDays', label: 'Hạn (ngày)', type: 'number', required: true }, { key: 'price', label: 'Giá (VND)', type: 'number', required: true }, { key: 'status', label: 'Trạng thái', type: 'select', options: status(['ACTIVE', 'Đang bán'], ['STOPPED', 'Ngưng bán']), initial: 'ACTIVE' }, { key: 'resourceTypes', label: 'Dùng cho', type: 'types', initial: [] }],
  },
  {
    key: 'addons', label: 'Thiết bị thuê', path: '/api/admin/addons', view: ALL, create: MANAGERS, remove: MANAGERS,
    columns: [{ label: 'Mã', value: (r) => <b>{str(r.code)}</b> }, { label: 'Tên', value: (r) => str(r.name) }, { label: 'Tồn kho', value: (r) => str(r.stock), num: true }, { label: 'Giá / 30 phút', value: (r) => money(Number(r.pricePerBlock)), num: true }, { label: 'Trạng thái', value: (r) => <Badge value={str(r.status)} label={label(ACTIVE, r.status)} /> }],
    fields: [branchField, { key: 'code', label: 'Mã', required: true }, { key: 'name', label: 'Tên', required: true }, { key: 'stock', label: 'Tồn kho', type: 'number', required: true }, { key: 'pricePerBlock', label: 'Giá mỗi 30 phút (VND)', type: 'number', required: true }, { key: 'status', label: 'Trạng thái', type: 'select', options: ACTIVE, initial: 'ACTIVE' }],
  },
  {
    key: 'menu-items', label: 'Thực đơn', path: '/api/admin/menu-items', view: ALL, create: MANAGERS, remove: MANAGERS,
    columns: [{ label: 'Tên', value: (r) => str(r.name) }, { label: 'Giá', value: (r) => money(Number(r.price)), num: true }, { label: 'Loại', value: (r) => (r.drink ? 'Đồ uống' : 'Đồ ăn') }, { label: 'Phục vụ', value: (r) => <Badge value={r.available ? 'ACTIVE' : 'INACTIVE'} label={r.available ? 'Đang bán' : 'Hết'} /> }],
    fields: [branchField, { key: 'categoryId', label: 'Nhóm', type: 'select', required: true, source: { path: '/api/admin/menu-categories', label: (r) => str(r.name) } }, { key: 'name', label: 'Tên', required: true }, { key: 'price', label: 'Giá (VND)', type: 'number', required: true }, { key: 'available', label: 'Đang bán', type: 'checkbox', initial: true }, { key: 'drink', label: 'Là đồ uống (được tính cốc miễn phí)', type: 'checkbox', initial: false }],
  },
  {
    key: 'menu-categories', label: 'Nhóm món', path: '/api/admin/menu-categories', view: ALL, create: MANAGERS, remove: MANAGERS,
    columns: [{ label: 'Tên', value: (r) => str(r.name) }, { label: 'Thứ tự', value: (r) => str(r.sortOrder), num: true }],
    fields: [{ key: 'name', label: 'Tên', required: true }, { key: 'sortOrder', label: 'Thứ tự', type: 'number', initial: 1, required: true }],
  },
  {
    key: 'zones', label: 'Khu vực', path: '/api/admin/zones', view: ALL, create: MANAGERS, remove: MANAGERS,
    columns: [{ label: 'Tên', value: (r) => str(r.name) }, { label: 'Tầng', value: (r) => str(r.floor), num: true }],
    fields: [branchField, { key: 'name', label: 'Tên', required: true }, { key: 'floor', label: 'Tầng', type: 'number', required: true, initial: 1 }],
  },
  {
    key: 'branches', label: 'Chi nhánh', path: '/api/admin/branches', view: ALL, create: ['ADMIN'], remove: ['ADMIN'],
    columns: [{ label: 'Mã', value: (r) => <b>{str(r.code)}</b> }, { label: 'Tên', value: (r) => str(r.name) }, { label: 'Địa chỉ', value: (r) => str(r.address) }, { label: 'Giờ mở cửa', value: (r) => `${str(r.openTime).slice(0, 5)}–${str(r.closeTime).slice(0, 5)}` }, { label: 'Trạng thái', value: (r) => <Badge value={str(r.status)} label={r.status === 'ACTIVE' ? 'Mở cửa' : 'Đóng'} /> }],
    fields: [{ key: 'code', label: 'Mã', required: true }, { key: 'name', label: 'Tên', required: true }, { key: 'address', label: 'Địa chỉ', required: true }, { key: 'openTime', label: 'Mở cửa', type: 'time', required: true, initial: '07:00' }, { key: 'closeTime', label: 'Đóng cửa', type: 'time', required: true, initial: '22:00' }, { key: 'status', label: 'Trạng thái', type: 'select', options: status(['ACTIVE', 'Mở cửa'], ['CLOSED', 'Đóng']), initial: 'ACTIVE' }],
  },
  {
    key: 'amenities', label: 'Tiện ích', path: '/api/admin/amenities', view: ALL, create: MANAGERS, remove: MANAGERS,
    columns: [{ label: 'Mã', value: (r) => <b>{str(r.code)}</b> }, { label: 'Tên', value: (r) => str(r.name) }],
    fields: [{ key: 'code', label: 'Mã', required: true }, { key: 'name', label: 'Tên', required: true }],
  },
  {
    key: 'resource-types', label: 'Loại chỗ', path: '/api/admin/resource-types', view: ALL, create: ['ADMIN'], remove: ['ADMIN'],
    columns: [{ label: 'Mã', value: (r) => <b>{str(r.code)}</b> }, { label: 'Tên', value: (r) => str(r.name) }, { label: 'Mô tả', value: (r) => str(r.description) }],
    fields: [{ key: 'code', label: 'Mã', type: 'select', options: typeOptions, required: true }, { key: 'name', label: 'Tên', required: true }, { key: 'description', label: 'Mô tả' }],
  },
  {
    key: 'customers', label: 'Khách hàng', path: '/api/admin/customers', view: ALL, create: ALL, remove: ['ADMIN'],
    columns: [{ label: 'Họ tên', value: (r) => str(r.fullName) }, { label: 'SĐT', value: (r) => str(r.phone) }, { label: 'Email', value: (r) => str(r.email) }, { label: 'Tài khoản', value: (r) => (r.hasAccount ? 'Có' : 'Vãng lai') }],
    fields: [{ key: 'fullName', label: 'Họ tên', required: true }, { key: 'phone', label: 'SĐT', required: true }, { key: 'email', label: 'Email' }, { key: 'notifyBeforeMinutes', label: 'Báo trước khi hết giờ', type: 'select', options: ['10', '15', '30'].map((v) => ({ value: v, label: `${v} phút` })), initial: '15', write: Number }, { key: 'preferredChannel', label: 'Kênh nhận tin', type: 'select', options: Object.entries(CHANNEL_LABEL).map(([value, l]) => ({ value, label: l })), initial: 'SMS' }],
  },
  {
    key: 'staff', label: 'Nhân viên', path: '/api/admin/staff', view: MANAGERS, create: ['ADMIN'], remove: ['ADMIN'],
    columns: [{ label: 'Họ tên', value: (r) => str(r.fullName) }, { label: 'Email', value: (r) => str(r.email) }, { label: 'Vai trò', value: (r) => ROLE_LABEL[str(r.role)] }, { label: 'Hạn mức đền bù', value: (r) => money(Number(r.compensationLimit)), num: true }, { label: 'Trạng thái', value: (r) => <Badge value={str(r.status)} label={r.status === 'ACTIVE' ? 'Hoạt động' : 'Bị khóa'} /> }],
    fields: [{ key: 'fullName', label: 'Họ tên', required: true }, { key: 'email', label: 'Email', required: true }, { key: 'password', label: 'Mật khẩu', type: 'password', hint: 'Khi sửa, bỏ trống = giữ mật khẩu cũ' }, { key: 'role', label: 'Vai trò', type: 'select', options: Object.entries(ROLE_LABEL).map(([value, l]) => ({ value, label: l })), required: true, initial: 'RECEPTIONIST' }, { ...branchField, required: false, hint: 'Bỏ trống = toàn hệ thống' }, { key: 'compensationLimit', label: 'Hạn mức đền bù (VND)', type: 'number', initial: 0, required: true }, { key: 'status', label: 'Trạng thái', type: 'select', options: status(['ACTIVE', 'Hoạt động'], ['LOCKED', 'Khóa']), initial: 'ACTIVE' }],
  },
]

export function CatalogPage() {
  const { user } = useAuth()
  const role = user!.role!
  const visible = ENTITIES.filter((e) => e.view.includes(role))
  const [key, setKey] = useState(visible[0].key)
  const entity = visible.find((e) => e.key === key) ?? visible[0]
  return (
    <div className="stack">
      <h1>Danh mục</h1>
      <div className="tabs">{visible.map((e) => <button key={e.key} type="button" className={`tab ${e.key === key ? 'on' : ''}`} onClick={() => setKey(e.key)}>{e.label}</button>)}</div>
      <EntityTable key={entity.key} entity={entity} role={role} />
    </div>
  )
}

function EntityTable({ entity, role }: { entity: Entity; role: StaffRole }) {
  const { data, error, reload } = useLoad(() => api.get<Row[]>(entity.path), [entity.path])
  const [editing, setEditing] = useState<Row | 'new' | null>(null)
  const [deleting, setDeleting] = useState<Row | null>(null)
  const [selling, setSelling] = useState<Row | null>(null)
  const { busy, run } = useAction()
  const canCreate = entity.create.includes(role)
  // Ngày lễ chỉ thêm / xóa; loại bản ghi khác sửa được nếu tạo được (quản lý được sửa chi nhánh của mình).
  const canEdit = entity.key !== 'holidays' && (canCreate || (entity.key === 'branches' && role === 'MANAGER'))
  const canRemove = entity.remove.includes(role)
  const remove = async () => { if (await run(() => api.del(`${entity.path}/${deleting!.id}`), 'Đã xóa')) { setDeleting(null); reload() } }
  if (!data) return <Loading error={error} retry={reload} />
  return (
    <>
      <div className="card card-tight scroll-x">
        <div className="card-head"><span className="muted">{data.length} bản ghi</span>{canCreate && <Button className="btn-sm" onClick={() => setEditing('new')}>Thêm {entity.label.toLowerCase()}</Button>}</div>
        {data.length === 0 ? <Empty>Chưa có bản ghi nào.</Empty> : (
          <table>
            <thead><tr>{entity.columns.map((c) => <th key={c.label} className={c.num ? 'num' : undefined}>{c.label}</th>)}<th /></tr></thead>
            <tbody>{data.map((r) => (
              <tr key={r.id}>
                {entity.columns.map((c) => <td key={c.label} className={c.num ? 'num' : undefined}>{c.value(r)}</td>)}
                <td><div className="actions">
                  {entity.key === 'customers' && <Button kind="soft" className="btn-sm" onClick={() => setSelling(r)}>Bán gói</Button>}
                  {canEdit && <Button kind="ghost" className="btn-sm" onClick={() => setEditing(r)}>Sửa</Button>}
                  {canRemove && <Button kind="danger" className="btn-sm" onClick={() => setDeleting(r)}>Xóa</Button>}
                </div></td>
              </tr>
            ))}</tbody>
          </table>
        )}
      </div>
      {editing && <EntityForm entity={entity} row={editing === 'new' ? null : editing} onClose={() => setEditing(null)} onSaved={() => { setEditing(null); reload() }} />}
      {selling && <SellPlan customer={selling} onClose={() => setSelling(null)} />}
      {deleting && (
        <Modal title={`Xóa ${entity.label.toLowerCase()}`} onClose={() => setDeleting(null)}>
          <div className="stack"><p>Xóa “{str(deleting.name ?? deleting.fullName ?? deleting.label ?? deleting.code)}”? Bản ghi đang được dùng sẽ không xóa được.</p><Button kind="danger" busy={busy} onClick={remove}>Xóa</Button></div>
        </Modal>
      )}
    </>
  )
}

/** membership.md Prompt 2: lễ tân bán gói tại quầy. */
function SellPlan({ customer, onClose }: { customer: Row; onClose: () => void }) {
  const { data } = useLoad(() => api.get<MembershipPlan[]>('/api/membership-plans'), [])
  const [planId, setPlanId] = useState('')
  const [method, setMethod] = useState('CASH')
  const { busy, run } = useAction()
  const submit = async () => { if (await run(() => api.post(`/api/customers/${customer.id}/memberships`, { planId: Number(planId), method }), 'Đã bán và kích hoạt gói')) onClose() }
  return (
    <Modal title={`Bán gói cho ${str(customer.fullName)}`} onClose={onClose}>
      <form className="stack" onSubmit={(e) => { e.preventDefault(); void submit() }}>
        <Field label="Gói"><select required value={planId} onChange={(e) => setPlanId(e.target.value)}><option value="" disabled>Chọn gói</option>{data?.map((p) => <option key={p.id} value={p.id}>{p.name}, {money(p.price)}</option>)}</select></Field>
        <Field label="Thu bằng"><select value={method} onChange={(e) => setMethod(e.target.value)}><option value="CASH">Tiền mặt</option><option value="POS">Máy POS</option></select></Field>
        <Button type="submit" busy={busy}>Đã nhận tiền, kích hoạt gói</Button>
      </form>
    </Modal>
  )
}

function initialValue(f: FieldDef, row: Row | null): unknown {
  if (!row) return f.initial ?? (f.type === 'checkbox' ? false : '')
  const raw = f.read ? f.read(row) : row[f.key]
  if (f.type === 'datetime') return str(raw).slice(0, 16)
  if (f.type === 'time') return str(raw).slice(0, 5)
  if (f.type === 'types' || f.type === 'amenities') return raw ?? []
  if (f.type === 'checkbox') return Boolean(raw)
  return str(raw)
}

function toPayload(f: FieldDef, value: unknown): unknown {
  if (f.type === 'checkbox' || f.type === 'types') return value
  if (f.type === 'amenities') return (value as { code: string; quantity: number }[]).map((a) => ({ code: a.code, quantity: a.quantity }))
  if (value === '' || value === null) return null
  if (f.write) return f.write(value)
  if (f.type === 'number' || f.source) return Number(value)
  if (f.type === 'datetime') return `${value}:00`
  if (f.type === 'time') return `${value}:00`
  return value
}

function EntityForm({ entity, row, onClose, onSaved }: { entity: Entity; row: Row | null; onClose: () => void; onSaved: () => void }) {
  const [values, setValues] = useState<Record<string, unknown>>(() => Object.fromEntries(entity.fields.map((f) => [f.key, initialValue(f, row)])))
  const { busy, run } = useAction()
  const set = (key: string, value: unknown) => setValues((v) => ({ ...v, [key]: value }))
  const submit = async () => {
    const payload = Object.fromEntries(entity.fields.map((f) => [f.key, toPayload(f, values[f.key])]))
    if (await run(() => (row ? api.put(`${entity.path}/${row.id}`, payload) : api.post(entity.path, payload)), 'Đã lưu')) onSaved()
  }
  return (
    <Modal title={`${row ? 'Sửa' : 'Thêm'} ${entity.label.toLowerCase()}`} onClose={onClose} wide={entity.fields.length > 6}>
      <form className="stack" onSubmit={(e) => { e.preventDefault(); void submit() }}>
        <div className="grid-form">
          {entity.fields.filter((f) => f.type !== 'types' && f.type !== 'amenities').map((f) => <Input key={f.key} def={f} value={values[f.key]} isNew={!row} onChange={(v) => set(f.key, v)} />)}
        </div>
        {entity.fields.filter((f) => f.type === 'types').map((f) => <TypesInput key={f.key} def={f} value={values[f.key] as string[]} onChange={(v) => set(f.key, v)} />)}
        {entity.fields.filter((f) => f.type === 'amenities').map((f) => <AmenitiesInput key={f.key} value={values[f.key] as AmenityValue[]} onChange={(v) => set(f.key, v)} />)}
        <Button type="submit" busy={busy}>Lưu</Button>
      </form>
    </Modal>
  )
}

function Input({ def, value, isNew, onChange }: { def: FieldDef; value: unknown; isNew: boolean; onChange: (v: unknown) => void }) {
  const { data } = useLoad(async () => (def.source ? await api.get<Row[]>(def.source.path) : []), [def.source?.path])
  if (def.type === 'checkbox') return <label className="check"><input type="checkbox" checked={Boolean(value)} onChange={(e) => onChange(e.target.checked)} />{def.label}</label>
  const required = def.required || (def.type === 'password' && isNew)
  if (def.type === 'select') {
    const options = def.source ? (data ?? []).map((r) => ({ value: String(r.id), label: def.source!.label(r) })) : def.options!
    return <Field label={def.label} hint={def.hint}><select required={required} value={str(value)} onChange={(e) => onChange(e.target.value)}><option value="" disabled={required}>{required ? 'Chọn' : 'Không chọn'}</option>{options.map((o) => <option key={o.value} value={o.value}>{o.label}</option>)}</select></Field>
  }
  const type = def.type === 'datetime' ? 'datetime-local' : def.type ?? 'text'
  return <Field label={def.label} hint={def.hint}><input type={type} required={required} autoComplete={def.type === 'password' ? 'new-password' : 'off'} value={str(value)} onChange={(e) => onChange(e.target.value)} /></Field>
}

function TypesInput({ def, value, onChange }: { def: FieldDef; value: string[]; onChange: (v: string[]) => void }) {
  return (
    <div className="stack-sm"><span className="field-label">{def.label}</span>
      <div className="chips">{RESOURCE_TYPES.map((t) => <button key={t} type="button" aria-pressed={value.includes(t)} className={`chip ${value.includes(t) ? 'on' : ''}`} onClick={() => onChange(value.includes(t) ? value.filter((x) => x !== t) : [...value, t])}>{TYPE_LABEL[t]}</button>)}</div>
    </div>
  )
}

interface AmenityValue { code: string; name?: string; quantity: number }

function AmenitiesInput({ value, onChange }: { value: AmenityValue[]; onChange: (v: AmenityValue[]) => void }) {
  const { data } = useLoad(() => api.get<{ code: string; name: string }[]>('/api/amenities'), [])
  const quantity = (code: string) => value.find((a) => a.code === code)?.quantity ?? 0
  const set = (code: string, q: number) => onChange([...value.filter((a) => a.code !== code), ...(q > 0 ? [{ code, quantity: q }] : [])])
  return (
    <div className="stack-sm"><span className="field-label">Tiện ích (số lượng)</span>
      <div className="grid-form">{data?.map((a) => <label key={a.code} className="row between"><span>{a.name}</span><input type="number" min={0} style={{ width: 76 }} value={quantity(a.code)} onChange={(e) => set(a.code, Math.max(0, Number(e.target.value)))} /></label>)}</div>
    </div>
  )
}
