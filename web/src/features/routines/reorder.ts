// Dragging a list's rows into another order, by a handle on each row. The
// row follows the pointer (mouse, finger or pen) and the others make room;
// letting go calls onMove once. Near the top or bottom of the window the
// page scrolls by itself, so a row can go further than the screen shows.
// No library: rows are one height apart, so where the dragged row's middle
// is says where it goes.
import { useEffect, useRef, useState, type CSSProperties, type PointerEvent } from 'react';

interface Geometry {
  from: number;
  /** Where the pointer started, and each row's middle, in page coordinates. */
  startY: number;
  middles: number[];
  height: number;
  /** The pointer now, in the window. */
  clientY: number;
}

/** How close to the window's top or bottom the page starts scrolling (the phone's tab bar sits at the bottom). */
const EDGE_TOP = 72;
const EDGE_BOTTOM = 120;

export function useReorder<T extends HTMLElement>(onMove: (from: number, to: number) => void) {
  const list = useRef<T>(null);
  const geometry = useRef<Geometry | null>(null);
  const frame = useRef(0);
  const [drag, setDrag] = useState<{ from: number; to: number; dy: number } | null>(null);

  function where(g: Geometry) {
    const dy = g.clientY + window.scrollY - g.startY;
    const middle = g.middles[g.from] + dy;
    // Its place: after every other row whose middle it has passed.
    const to = g.middles.filter((m, i) => i !== g.from && m < middle).length;
    return { from: g.from, to, dy };
  }

  // While a row is held near an edge, scroll a little every frame.
  function scrollLoop() {
    const g = geometry.current;
    if (!g) return;
    const up = g.clientY < EDGE_TOP;
    const down = g.clientY > window.innerHeight - EDGE_BOTTOM;
    if (up || down) {
      const depth = up ? EDGE_TOP - g.clientY : g.clientY - (window.innerHeight - EDGE_BOTTOM);
      window.scrollBy(0, (up ? -1 : 1) * Math.min(18, 4 + depth / 6));
      setDrag(where(g));
    }
    frame.current = requestAnimationFrame(scrollLoop);
  }
  useEffect(() => () => cancelAnimationFrame(frame.current), []);

  function finish(commit: boolean) {
    const g = geometry.current;
    if (!g) return;
    const { from, to } = where(g);
    geometry.current = null;
    cancelAnimationFrame(frame.current);
    setDrag(null);
    if (commit && to !== from) onMove(from, to);
  }

  /** Props for a row's handle. */
  function handle(index: number) {
    return {
      onPointerDown(e: PointerEvent<HTMLElement>) {
        if (e.button !== 0 || !list.current) return;
        const rows = Array.from(list.current.children) as HTMLElement[];
        const rects = rows.map((r) => r.getBoundingClientRect());
        geometry.current = {
          from: index,
          startY: e.clientY + window.scrollY,
          middles: rects.map((r) => r.top + window.scrollY + r.height / 2),
          height: rects[index].height,
          clientY: e.clientY,
        };
        e.currentTarget.setPointerCapture(e.pointerId);
        e.preventDefault(); // no text selection, no focus ring from a mouse
        setDrag({ from: index, to: index, dy: 0 });
        frame.current = requestAnimationFrame(scrollLoop);
      },
      onPointerMove(e: PointerEvent<HTMLElement>) {
        const g = geometry.current;
        if (!g) return;
        g.clientY = e.clientY;
        setDrag(where(g));
      },
      onPointerUp(e: PointerEvent<HTMLElement>) {
        if (geometry.current) geometry.current.clientY = e.clientY;
        finish(true);
      },
      onPointerCancel() {
        finish(false);
      },
    };
  }

  /** Where a row is drawn while something is dragged. */
  function rowStyle(index: number): CSSProperties | undefined {
    if (!drag || !geometry.current) return undefined;
    const { from, to, dy } = drag;
    const h = geometry.current.height;
    if (index === from) return { transform: `translateY(${dy}px)` };
    if (from < to && index > from && index <= to) return { transform: `translateY(${-h}px)` };
    if (from > to && index >= to && index < from) return { transform: `translateY(${h}px)` };
    return undefined;
  }

  return { list, handle, rowStyle, dragging: drag?.from ?? null };
}

export type ReorderHandle = ReturnType<ReturnType<typeof useReorder>['handle']>;
