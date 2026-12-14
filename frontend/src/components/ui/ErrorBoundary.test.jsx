import { fireEvent, render, screen } from '@testing-library/react';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { ErrorBoundary } from './ErrorBoundary.jsx';

function ExplodingChild({ shouldThrow }) {
  if (shouldThrow) {
    throw new Error('Internal secret stack detail: token-xyz-999');
  }
  return <div>Healthy Child Content</div>;
}

describe('ErrorBoundary', () => {
  beforeEach(() => {
    vi.spyOn(console, 'error').mockImplementation(() => {});
  });

  afterEach(() => {
    vi.restoreAllMocks();
  });

  it('renders clean fallback UI without exposing internal error messages or stack traces', () => {
    const onReload = vi.fn();
    const onReturnHome = vi.fn();

    render(
      <ErrorBoundary onReload={onReload} onReturnHome={onReturnHome}>
        <ExplodingChild shouldThrow />
      </ErrorBoundary>
    );

    const alert = screen.getByRole('alert');
    expect(alert).toHaveTextContent('Something went wrong');
    expect(alert).not.toHaveTextContent('Internal secret stack detail');
    expect(alert).not.toHaveTextContent('token-xyz-999');

    fireEvent.click(screen.getByRole('button', { name: /Reload Page/i }));
    expect(onReload).toHaveBeenCalledTimes(1);

    fireEvent.click(screen.getByRole('button', { name: /Return to Resumes/i }));
    expect(onReturnHome).toHaveBeenCalledTimes(1);
  });

  it('recovers cleanly when resetKey changes', () => {
    const { rerender } = render(
      <ErrorBoundary resetKey="/broken">
        <ExplodingChild shouldThrow />
      </ErrorBoundary>
    );
    expect(screen.getByRole('alert')).toBeInTheDocument();

    rerender(
      <ErrorBoundary resetKey="/recovered">
        <ExplodingChild shouldThrow={false} />
      </ErrorBoundary>
    );

    expect(screen.queryByRole('alert')).not.toBeInTheDocument();
    expect(screen.getByText('Healthy Child Content')).toBeInTheDocument();
  });
});
