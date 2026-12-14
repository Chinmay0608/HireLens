import { BrowserRouter, Navigate, Route, Routes } from 'react-router-dom';
import { AppShell } from '../components/layout/AppShell.jsx';
import { HomePage } from './HomePage.jsx';
import { ResumesPage } from '../features/upload/ResumesPage.jsx';
import { AnalyzePage } from '../features/analysis/AnalyzePage.jsx';
import { FixerPage } from '../features/fixer/FixerPage.jsx';
import { AutopilotCommandPage } from '../features/apply/AutopilotCommandPage.jsx';
import { ApplyOutreachPage } from '../features/apply/ApplyOutreachPage.jsx';
import { ApplyTrackerPage } from '../features/apply/ApplyTrackerPage.jsx';
import { ApplyProfilePage } from '../features/apply/ApplyProfilePage.jsx';
import { ApplyErrorBoundaryRoute } from '../features/apply/ApplyErrorBoundaryRoute.jsx';
import { LoginPage } from '../features/auth/LoginPage.jsx';
import { RegisterPage } from '../features/auth/RegisterPage.jsx';
import { ProtectedRoute } from '../features/auth/ProtectedRoute.jsx';

export function AppRouter() {
  return (
    <BrowserRouter>
      <Routes>
        <Route element={<AppShell />}>
          <Route path="/login" element={<LoginPage />} />
          <Route path="/register" element={<RegisterPage />} />
          <Route path="/status" element={<HomePage />} />

          <Route element={<ProtectedRoute />}>
            <Route path="/" element={<ResumesPage />} />
            <Route path="/analyze" element={<AnalyzePage />} />
            <Route path="/analyses/:id" element={<AnalyzePage />} />
            <Route path="/fixer" element={<FixerPage />} />
            <Route path="/fixer/:sessionId" element={<FixerPage />} />
            <Route element={<ApplyErrorBoundaryRoute />}>
              <Route path="/apply" element={<AutopilotCommandPage />} />
              <Route path="/apply/outreach" element={<ApplyOutreachPage />} />
              <Route path="/apply/tracker" element={<ApplyTrackerPage />} />
              <Route path="/apply/profile" element={<ApplyProfilePage />} />
            </Route>
          </Route>

          <Route path="*" element={<Navigate to="/" replace />} />
        </Route>
      </Routes>
    </BrowserRouter>
  );
}
