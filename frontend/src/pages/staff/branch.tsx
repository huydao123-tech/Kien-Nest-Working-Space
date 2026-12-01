import { createContext, useContext, useMemo, useState, type ReactNode } from 'react'
import { api } from '../../lib/api'
import { useAuth } from '../../lib/auth'
import type { Branch } from '../../lib/types'
import { Empty, Loading, useLoad } from '../../lib/ui'

interface BranchState { branch: Branch; branches: Branch[]; choose: (id: number) => void; fixed: boolean }
const BranchContext = createContext<BranchState | null>(null)

/** Chi nhánh đang làm việc: nhân viên thuộc chi nhánh thì cố định, quản trị toàn hệ thống được chọn (FR-AUTH-04). */
export function BranchProvider({ children }: { children: ReactNode }) {
  const { user } = useAuth()
  const { data, error, reload } = useLoad(() => api.get<Branch[]>('/api/branches'), [])
  const [chosen, setChosen] = useState<number | null>(null)
  const fixedId = user?.branchId ?? null
  const value = useMemo(() => {
    const branch = data?.find((b) => b.id === (fixedId ?? chosen)) ?? data?.[0]
    return branch && data ? { branch, branches: data, choose: setChosen, fixed: fixedId !== null } : null
  }, [data, fixedId, chosen])
  if (!data) return <Loading error={error} retry={reload} />
  if (!value) return <Empty>Chưa có chi nhánh nào hoạt động.</Empty>
  return <BranchContext.Provider value={value}>{children}</BranchContext.Provider>
}

export function useBranch() {
  const value = useContext(BranchContext)
  if (!value) throw new Error('useBranch phải nằm trong BranchProvider')
  return value
}

export function BranchPicker() {
  const { branch, branches, choose, fixed } = useBranch()
  if (fixed) return <div style={{ padding: '0 10px 6px', fontSize: '0.85rem', opacity: 0.85 }}>{branch.name}</div>
  return (
    <select aria-label="Chi nhánh" value={branch.id} onChange={(e) => choose(Number(e.target.value))} style={{ color: 'var(--ink)', marginBottom: 6, maxWidth: 220 }}>
      {branches.map((b) => <option key={b.id} value={b.id}>{b.name}</option>)}
    </select>
  )
}
