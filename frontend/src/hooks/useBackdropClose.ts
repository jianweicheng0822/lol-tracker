/**
 * @file useBackdropClose.ts
 * @description Click-outside-to-close for modal backdrops that ignores drags ending on the backdrop.
 * @module frontend.hooks
 */
import { useRef } from "react";
import type { MouseEvent } from "react";

/**
 * Props to spread on a modal's backdrop. The modal closes only when the press AND the release
 * both land on the backdrop itself. A plain onClick would also close it when someone drags to
 * select text in an input (e.g. retyping a wrong password) and lets go outside the dialog: the
 * browser fires that click on the backdrop, the nearest element containing both points.
 */
export function useBackdropClose(onClose: () => void) {
  const pressedOnBackdrop = useRef(false);
  return {
    onMouseDown: (e: MouseEvent<HTMLElement>) => {
      pressedOnBackdrop.current = e.target === e.currentTarget;
    },
    onClick: (e: MouseEvent<HTMLElement>) => {
      const close = pressedOnBackdrop.current && e.target === e.currentTarget;
      pressedOnBackdrop.current = false;
      if (close) onClose();
    },
  };
}
