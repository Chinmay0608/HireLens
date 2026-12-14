import { NavLink } from 'react-router-dom';
import { ApplyNotificationsPopover } from './ApplyNotificationsPopover.jsx';

export function ApplyTopBar() {
  const linkClass = ({ isActive }) =>
    `rounded-lg px-3.5 py-1.5 text-xs font-medium transition ${
      isActive
        ? 'bg-indigo-600 text-white shadow-sm'
        : 'text-slate-300 hover:bg-slate-800/80 hover:text-white'
    }`;

  return (
    <div className="flex flex-wrap items-center justify-between gap-3 rounded-2xl border border-slate-800 bg-slate-900/70 px-4 py-2.5">
      <nav aria-label="Apply workspace navigation" className="flex flex-wrap items-center gap-1.5">
        <NavLink to="/apply" end className={linkClass}>
          Autopilot
        </NavLink>
        <NavLink to="/apply/outreach" className={linkClass}>
          Cold Outreach
        </NavLink>
        <NavLink to="/apply/profile" className={linkClass}>
          Profile & Memory
        </NavLink>
        <NavLink to="/apply/tracker" className={linkClass}>
          Submitted Applications
        </NavLink>
      </nav>

      <div className="flex items-center gap-2">
        <ApplyNotificationsPopover />
      </div>
    </div>
  );
}
