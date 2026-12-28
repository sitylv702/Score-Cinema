"""Poll UI state from the test runner without page-side string evaluation.

Playwright's wait_for_function poller calls eval in the page, which conflicts
with the production script-src 'self' policy. Direct debugger evaluation can
read the same state without changing that policy or enabling bypass_csp.
"""
import time


def wait_until(page, expression, *, timeout=30_000, interval=50):
    """Wait for a truthy expression/function result; retain errors and a deadline."""
    if timeout <= 0 or interval <= 0:
        raise ValueError('UI waits require a positive timeout and polling interval')
    deadline = time.monotonic() + timeout / 1000
    while True:
        result = page.evaluate(expression)
        if result:
            return result
        remaining = deadline - time.monotonic()
        if remaining <= 0:
            raise TimeoutError(f'UI condition did not become true in {timeout} ms: {expression}')
        # A Playwright call keeps route handlers/bridge replies pumping between
        # reads. The page stays responsive; no eval-based page poller is used.
        page.wait_for_timeout(min(interval, remaining * 1000))
