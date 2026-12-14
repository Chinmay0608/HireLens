import { Component } from 'react';

export class ErrorBoundary extends Component {
  constructor(props) {
    super(props);
    this.state = { hasError: false };
  }

  static getDerivedStateFromError() {
    return { hasError: true };
  }

  componentDidCatch() {
    // Intentionally avoid rendering or leaking internal error/stack details to the UI.
  }

  componentDidUpdate(prevProps) {
    if (this.state.hasError && prevProps.resetKey !== this.props.resetKey) {
      this.setState({ hasError: false });
    }
  }

  handleReload = () => {
    if (typeof this.props.onReload === 'function') {
      this.props.onReload();
      return;
    }
    if (typeof window !== 'undefined' && window.location) {
      window.location.reload();
    }
  };

  handleReturnToResumes = () => {
    this.setState({ hasError: false });
    if (typeof this.props.onReturnHome === 'function') {
      this.props.onReturnHome();
      return;
    }
    if (typeof window !== 'undefined' && window.location) {
      window.location.assign('/');
    }
  };

  render() {
    if (!this.state.hasError) {
      return this.props.children;
    }

    const title = this.props.title || 'Something went wrong';
    const description =
      this.props.description ||
      'This view encountered an unexpected rendering error. Your stored resumes and analysis reports have not been affected.';
    const reloadLabel = this.props.reloadLabel || 'Reload Page';
    const returnHomeLabel = this.props.returnHomeLabel || 'Return to Resumes';

    return (
      <div className="flex min-h-[55vh] items-center justify-center px-4 py-12">
        <div
          role="alert"
          className="w-full max-w-md rounded-2xl border border-slate-800 bg-slate-900/80 p-8 text-center shadow-xl"
        >
          <p className="text-xs font-semibold uppercase tracking-widest text-rose-400">
            Unexpected UI Error
          </p>
          <h1 className="mt-2 text-xl font-semibold text-white">{title}</h1>
          <p className="mt-2 text-sm text-slate-400">{description}</p>

          <div className="mt-6 flex flex-wrap items-center justify-center gap-3">
            <button
              type="button"
              onClick={this.handleReload}
              className="rounded-xl bg-indigo-600 px-4 py-2 text-xs font-semibold text-white transition hover:bg-indigo-500"
            >
              {reloadLabel}
            </button>
            <button
              type="button"
              onClick={this.handleReturnToResumes}
              className="rounded-xl border border-slate-700 bg-slate-800 px-4 py-2 text-xs font-semibold text-slate-200 transition hover:bg-slate-700"
            >
              {returnHomeLabel}
            </button>
          </div>
        </div>
      </div>
    );
  }
}
