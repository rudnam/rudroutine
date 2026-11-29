// Dragging a list's rows into another order, by a handle on each row. The
// row follows the pointer (mouse, finger or pen) and the others make room;
// letting go calls onMove once. No library: rows are one height apart, so
// where the dragged row's middle is says where it goes.
import { useRef, useState, type CSSProperties, type PointerEvent } from 'react';

interface Geometry {
  from: number;
  startY: number;
  /** Each row's middle, and the dragged row's height, when the drag began. */
  middles: number[];
  height: number;
}

export function useReorder<T extends HTMLElement>(onMove: (from: number, to: number) => void) {
  const list = useRef<T>(null);
  const geometry = useRef<Geometry | null>(null);
  const [drag, setDrag] = useState<{ from: number; to: number; dy: number } | null>(null);

  function where(g: Geometry, y: number) {
    const dy = y - g.startY;
    const middle = g.middles[g.from] + dy;
    // Its place: after every other row whose middle it has passed.
    const to = g.middles.filter((m, i) => i !== g.from && m < middle).length;
    return { from: g.from, to, dy };
  }

  /** Props for a row's handle. */
  function handle(index: number) {
    return {
      onPointerDown(e: PointerEvent<HTMLElement>) {
        if (e.button !== 0 || !list.current) return;
        const rows = Array.from(list.current.children) as HTMLElement[];
        const rects = rows.map((r) => r.getBoundingClientRect());
        geometry.current = { from: index, startY: e.clientY, middles: rects.map((r) => r.top + r.height / 2), height: rects[index].height };
        e.currentTarget.setPointerCapture(e.pointerId);
        e.preventDefault(); // no text selection, no focus ring from a mouse
        setDrag({ from: index, to: index, dy: 0 });
      },
      onPointerMove(e: PointerEvent<HTMLElement>) {
        if (geometry.current) setDrag(where(geometry.current, e.clientY));
      },
      onPointerUp(e: PointerEvent<HTMLElement>) {
        const g = geometry.current;
        if (!g) return;
        const { from, to } = where(g, e.clientY);
        geometry.current = null;
        setDrag(null);
        if (to !== from) onMove(from, to);
      },
      onPointerCancel() {
        geometry.current = null;
        setDrag(null);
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
