import { Outlet, useLocation, useNavigate } from 'react-router-dom';
import { ErrorBoundary } from '../../components/ui/ErrorBoundary.jsx';

/**
 * Route-level ErrorBoundary protecting all /apply/* workspace pages with clean recovery actions.
 */
export function ApplyErrorBoundaryRoute() {
  const location = useLocation();
  const navigate = useNavigate();

  return (
    <ErrorBoundary
      resetKey={location.pathname}
      title="Apply Workspace Encountered an Error"
      description="This HireLens Apply view encountered an unexpected rendering error. Your saved profile, drafts, approval snapshots, and verified submission receipts are completely safe."
      reloadLabel="Reload Apply Workspace"
      returnHomeLabel="Return to Autopilot"
      onReturnHome={() => navigate('/apply')}
    >
      <Outlet />
    </ErrorBoundary>
  );
}
