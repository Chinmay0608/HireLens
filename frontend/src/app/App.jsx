import { AppProviders } from './providers.jsx';
import { AppRouter } from './router.jsx';
import { ErrorBoundary } from '../components/ui/ErrorBoundary.jsx';

export default function App() {
  return (
    <ErrorBoundary>
      <AppProviders>
        <AppRouter />
      </AppProviders>
    </ErrorBoundary>
  );
}
