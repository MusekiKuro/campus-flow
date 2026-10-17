import { useLayoutEffect, useRef } from 'react';

const focusableSelector =
  'a[href], button:not([disabled]), input:not([disabled]):not([type="hidden"]), select:not([disabled]), textarea:not([disabled]), [tabindex]:not([tabindex="-1"])';

const focusableElements = (container: HTMLElement): HTMLElement[] =>
  Array.from(container.querySelectorAll<HTMLElement>(focusableSelector)).filter(
    element => !element.hasAttribute('disabled') && element.getAttribute('aria-hidden') !== 'true' && !element.closest('[hidden], [inert]'),
  );

export const useModalFocus = (open: boolean, onDismiss: () => void, dismissDisabled = false) => {
  const dialogRef = useRef<HTMLElement>(null);
  const triggerRef = useRef<HTMLButtonElement>(null);
  const dismissRef = useRef(onDismiss);
  const dismissDisabledRef = useRef(dismissDisabled);
  dismissRef.current = onDismiss;
  dismissDisabledRef.current = dismissDisabled;

  useLayoutEffect(() => {
    if (!open) return undefined;
    const dialog = dialogRef.current;
    if (!dialog) return undefined;
    const active = document.activeElement;
    const trigger = triggerRef.current;
    const returnFocus = trigger?.isConnected ? trigger : active instanceof HTMLElement ? active : undefined;
    const focusInside = (preferInitial = false) => {
      const elements = focusableElements(dialog);
      const marked = preferInitial ? dialog.querySelector<HTMLElement>('[data-modal-initial-focus]') : null;
      const target = marked && elements.includes(marked) ? marked : elements[0];
      (target || dialog).focus();
    };

    focusInside(true);

    const handleKeyDown = (event: KeyboardEvent) => {
      if (event.key === 'Escape') {
        event.preventDefault();
        event.stopPropagation();
        if (!dismissDisabledRef.current) dismissRef.current();
        return;
      }
      if (event.key !== 'Tab') return;

      const elements = focusableElements(dialog);
      const first = elements[0];
      const last = elements[elements.length - 1];
      const focused = document.activeElement;
      if (!first || !last) {
        event.preventDefault();
        dialog.focus();
      } else if (!dialog.contains(focused) || focused === dialog) {
        event.preventDefault();
        (event.shiftKey ? last : first).focus();
      } else if (event.shiftKey && focused === first) {
        event.preventDefault();
        last.focus();
      } else if (!event.shiftKey && focused === last) {
        event.preventDefault();
        first.focus();
      }
    };

    const handleFocusIn = (event: FocusEvent) => {
      if (!(event.target instanceof Node) || dialog.contains(event.target)) return;
      focusInside(true);
    };

    document.addEventListener('keydown', handleKeyDown, true);
    document.addEventListener('focusin', handleFocusIn, true);
    return () => {
      document.removeEventListener('keydown', handleKeyDown, true);
      document.removeEventListener('focusin', handleFocusIn, true);
      if (returnFocus?.isConnected) returnFocus.focus();
    };
  }, [open]);

  return { dialogRef, triggerRef };
};
