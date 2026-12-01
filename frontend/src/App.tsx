import type { ReactNode } from 'react'
import { Link, Navigate, NavLink, Outlet, Route, Routes, useLocation } from 'react-router-dom'
import { useAuth } from './lib/auth'
import { ROLE_LABEL } from './lib/format'
import { Loading } from './lib/ui'
import type { StaffRole } from './lib/types'
import { BookingPage } from './pages/customer/BookingPage'
import { ForgotPage, LoginPage, RegisterPage } from './pages/customer/AccountPages'
import { GuestLookupPage } from './pages/customer/GuestLookupPage'
import { KioskPage } from './pages/customer/KioskPage'
import { MembershipPage } from './pages/customer/MembershipPage'
import { MyBookingsPage } from './pages/customer/MyBookingsPage'
import { PayPage } from './pages/customer/PayPage'
import { ProfilePage } from './pages/customer/ProfilePage'
import { SearchPage } from './pages/customer/SearchPage'
import { AuditPage, RefundsPage, SettingsPage } from './pages/staff/AdminPages'
import { BookingDeskPage, BookingSearchPage } from './pages/staff/BookingDesk'
import { CatalogPage } from './pages/staff/CatalogPage'
import { FloorEditorPage } from './pages/staff/FloorEditor'
import { CompensationsPage, MaintenancePage, OrdersPage, TicketsPage } from './pages/staff/ServicePages'
import { OpsPage } from './pages/staff/OpsPage'
import { ReportsPage } from './pages/staff/ReportsPage'
import { StaffLoginPage } from './pages/staff/StaffLoginPage'
import { BranchProvider, BranchPicker } from './pages/staff/branch'
import { WalkInPage } from './pages/staff/WalkInPage'

function CustomerLayout() {
  const { user, signOut } = useAuth()
  const customer = user?.type === 'CUSTOMER' ? user : null
  return (
    <>
      <header className="top">
        <div className="top-in">
          <Link to="/" className="logo">Cowork</Link>
          <nav>
            <NavLink to="/" end>Tìm chỗ</NavLink>
            <NavLink to="/goi-thanh-vien">Gói thành viên</NavLink>
            {customer ? <NavLink to="/don-cua-toi">Đơn của tôi</NavLink> : <NavLink to="/tra-cuu">Tra cứu đơn</NavLink>}
          </nav>
          {customer ? (
            <div className="row">
              <Link to="/ho-so">{customer.fullName}</Link>
              <button type="button" className="link" onClick={signOut}>Đăng xuất</button>
            </div>
          ) : user?.type === 'STAFF' ? (
            <Link to="/nhan-vien">Vào trang nhân viên</Link>
          ) : (
            <div className="row">
              <Link to="/dang-nhap">Đăng nhập</Link>
              <Link to="/dang-ky">Đăng ký</Link>
            </div>
          )}
        </div>
      </header>
      <Outlet />
    </>
  )
}

const MENU: { group: string; items: { to: string; label: string; roles: StaffRole[] }[] }[] = [
  {
    group: 'Vận hành',
    items: [
      { to: '/nhan-vien', label: 'Màn hình vận hành', roles: ['ADMIN', 'MANAGER', 'RECEPTIONIST', 'TECHNICIAN'] },
      { to: '/nhan-vien/walk-in', label: 'Tạo đơn tại quầy', roles: ['ADMIN', 'MANAGER', 'RECEPTIONIST'] },
      { to: '/nhan-vien/don', label: 'Đơn đặt chỗ', roles: ['ADMIN', 'MANAGER', 'RECEPTIONIST'] },
      { to: '/nhan-vien/goi-mon', label: 'Gọi món', roles: ['ADMIN', 'MANAGER', 'RECEPTIONIST'] },
      { to: '/nhan-vien/su-co', label: 'Sự cố', roles: ['ADMIN', 'MANAGER', 'RECEPTIONIST', 'TECHNICIAN'] },
      { to: '/nhan-vien/bao-tri', label: 'Bảo trì', roles: ['ADMIN', 'MANAGER', 'RECEPTIONIST', 'TECHNICIAN'] },
      { to: '/nhan-vien/den-bu', label: 'Đền bù', roles: ['ADMIN', 'MANAGER', 'RECEPTIONIST'] },
    ],
  },
  {
    group: 'Quản lý',
    items: [
      { to: '/nhan-vien/bao-cao', label: 'Báo cáo', roles: ['ADMIN', 'MANAGER'] },
      { to: '/nhan-vien/hoan-tien', label: 'Hoàn tiền', roles: ['ADMIN', 'MANAGER'] },
      { to: '/nhan-vien/so-do', label: 'Sơ đồ mặt bằng', roles: ['ADMIN', 'MANAGER'] },
      { to: '/nhan-vien/danh-muc', label: 'Danh mục', roles: ['ADMIN', 'MANAGER', 'RECEPTIONIST'] },
      { to: '/nhan-vien/tham-so', label: 'Tham số', roles: ['ADMIN', 'MANAGER'] },
      { to: '/nhan-vien/nhat-ky', label: 'Nhật ký', roles: ['ADMIN', 'MANAGER'] },
    ],
  },
]

function StaffLayout() {
  const { user, loading, signOut } = useAuth()
  const location = useLocation()
  if (loading) return <Loading />
  if (user?.type !== 'STAFF' || !user.role) return <Navigate to="/nhan-vien/dang-nhap" state={{ from: location.pathname }} replace />
  const role = user.role
  const allowed = MENU.flatMap((g) => g.items).find((i) => i.to === location.pathname)
  return (
    <BranchProvider>
      <div className="shell">
        <aside className="side">
          <Link to="/nhan-vien" className="logo">Cowork</Link>
          <BranchPicker />
          {MENU.map((g) => {
            const items = g.items.filter((i) => i.roles.includes(role))
            return items.length === 0 ? null : (
              <div key={g.group} style={{ display: 'contents' }}>
                <div className="side-group">{g.group}</div>
                {items.map((i) => <NavLink key={i.to} to={i.to} end={i.to === '/nhan-vien'}>{i.label}</NavLink>)}
              </div>
            )
          })}
          <div className="side-foot stack-sm">
            <div>{user.fullName}<br /><span style={{ opacity: 0.7 }}>{ROLE_LABEL[role]}</span></div>
            <button type="button" className="link" style={{ color: '#fff', textAlign: 'left' }} onClick={signOut}>Đăng xuất</button>
          </div>
        </aside>
        <main className="main">{allowed && !allowed.roles.includes(role) ? <p className="note">Vai trò của bạn không dùng chức năng này.</p> : <Outlet />}</main>
      </div>
    </BranchProvider>
  )
}

function CustomerOnly({ children }: { children: ReactNode }) {
  const { user, loading } = useAuth()
  const location = useLocation()
  if (loading) return <Loading />
  if (user?.type !== 'CUSTOMER') return <Navigate to="/dang-nhap" state={{ from: location.pathname }} replace />
  return children
}

export function App() {
  return (
    <Routes>
      <Route path="/kiosk" element={<KioskPage />} />
      <Route path="/nhan-vien/dang-nhap" element={<StaffLoginPage />} />
      <Route path="/nhan-vien" element={<StaffLayout />}>
        <Route index element={<OpsPage />} />
        <Route path="walk-in" element={<WalkInPage />} />
        <Route path="don" element={<BookingSearchPage />} />
        <Route path="don/:id" element={<BookingDeskPage />} />
        <Route path="goi-mon" element={<OrdersPage />} />
        <Route path="su-co" element={<TicketsPage />} />
        <Route path="bao-tri" element={<MaintenancePage />} />
        <Route path="den-bu" element={<CompensationsPage />} />
        <Route path="bao-cao" element={<ReportsPage />} />
        <Route path="hoan-tien" element={<RefundsPage />} />
        <Route path="so-do" element={<FloorEditorPage />} />
        <Route path="danh-muc" element={<CatalogPage />} />
        <Route path="tham-so" element={<SettingsPage />} />
        <Route path="nhat-ky" element={<AuditPage />} />
      </Route>
      <Route element={<CustomerLayout />}>
        <Route path="/" element={<SearchPage />} />
        <Route path="/dang-nhap" element={<LoginPage />} />
        <Route path="/dang-ky" element={<RegisterPage />} />
        <Route path="/quen-mat-khau" element={<ForgotPage />} />
        <Route path="/tra-cuu" element={<GuestLookupPage />} />
        <Route path="/goi-thanh-vien" element={<MembershipPage />} />
        <Route path="/thanh-toan/:bookingId" element={<PayPage />} />
        <Route path="/don/:id" element={<BookingPage />} />
        <Route path="/don-cua-toi" element={<CustomerOnly><MyBookingsPage /></CustomerOnly>} />
        <Route path="/ho-so" element={<CustomerOnly><ProfilePage /></CustomerOnly>} />
        <Route path="*" element={<Navigate to="/" replace />} />
      </Route>
    </Routes>
  )
}
