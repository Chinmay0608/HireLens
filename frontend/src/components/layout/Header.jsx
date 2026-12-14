import { Link, NavLink, useNavigate } from 'react-router-dom';
import { useAuth } from '../../features/auth/AuthContext.jsx';

export function Header() {
  const { authEnabled, isAuthenticated, user, logout } = useAuth();
  const navigate = useNavigate();

  const navLinkClass = ({ isActive }) =>
    `rounded-lg px-3 py-1.5 text-xs font-medium transition ${
      isActive
        ? 'bg-slate-800 text-white'
        : 'text-slate-400 hover:bg-slate-900 hover:text-slate-200'
    }`;

  function handleLogout() {
    logout();
    navigate('/login', { replace: true });
  }

  return (
    <header className="border-b border-slate-800/80 bg-slate-950/90 backdrop-blur">
      <div className="mx-auto flex h-16 max-w-6xl items-center justify-between px-4 sm:px-6 lg:px-8">
        <div className="flex items-center gap-6">
          <Link to="/" className="flex items-center gap-2.5">
            <span className="flex h-8 w-8 items-center justify-center rounded-lg bg-indigo-600 text-sm font-bold text-white">
              HL
            </span>
            <span className="text-base font-semibold tracking-tight text-white">
              HireLens
            </span>
          </Link>

          <nav aria-label="Primary navigation" className="flex items-center gap-1">
            {isAuthenticated && (
              <>
                <NavLink to="/" end className={navLinkClass}>
                  Resumes
                </NavLink>
                <NavLink to="/analyze" className={navLinkClass}>
                  Analyze
                </NavLink>
                <NavLink to="/fixer" className={navLinkClass}>
                  Resume Fixer
                </NavLink>
                <NavLink to="/apply" className={navLinkClass}>
                  Apply
                </NavLink>
              </>
            )}
            <NavLink to="/status" className={navLinkClass}>
              System Status
            </NavLink>
          </nav>
        </div>

        <div className="flex items-center gap-3">
          {!authEnabled ? (
            <span className="rounded-full border border-emerald-500/30 bg-emerald-950/40 px-3 py-1 text-xs text-emerald-300">
              Local Dev Mode
            </span>
          ) : isAuthenticated ? (
            <>
              <span
                className="hidden max-w-[200px] truncate text-xs text-slate-300 sm:inline"
                title={user?.email}
              >
                {user?.displayName || user?.email}
              </span>
              <button
                type="button"
                onClick={handleLogout}
                className="rounded-lg border border-slate-700 bg-slate-900 px-3 py-1.5 text-xs font-medium text-slate-200 transition hover:border-slate-600 hover:bg-slate-800"
              >
                Sign Out
              </button>
            </>
          ) : (
            <div className="flex items-center gap-2">
              <Link
                to="/login"
                className="rounded-lg px-3 py-1.5 text-xs font-medium text-slate-300 transition hover:bg-slate-900 hover:text-white"
              >
                Sign In
              </Link>
              <Link
                to="/register"
                className="rounded-lg bg-indigo-600 px-3 py-1.5 text-xs font-medium text-white transition hover:bg-indigo-500"
              >
                Register
              </Link>
            </div>
          )}
        </div>
      </div>
    </header>
  );
}
