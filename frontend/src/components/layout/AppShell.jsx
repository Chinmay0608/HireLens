import { Outlet, useLocation, useNavigate } from 'react-router-dom';
import { Header } from './Header.jsx';
import { ErrorBoundary } from '../ui/ErrorBoundary.jsx';

export function AppShell() {
  const location = useLocation();
  const navigate = useNavigate();

  return (
    <div className="flex min-h-screen flex-col bg-slate-950 text-slate-100">
      <Header />
      <main className="mx-auto w-full max-w-6xl flex-1 px-4 py-8 sm:px-6 lg:px-8">
        <ErrorBoundary
          resetKey={location.pathname}
          onReturnHome={() => navigate('/', { replace: true })}
        >
          <Outlet />
        </ErrorBoundary>
      </main>
    </div>
  );
}
