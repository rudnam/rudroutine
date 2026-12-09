// Taking something out, with a few seconds to take that back: the change
// shows at once, but is only sent when the "Undo" offer runs out, another
// change comes along, or the page is left. Closing the tab in those seconds
// loses the deletion, never the thing deleted.
import { useEffect, useRef, useState } from 'react';

export interface Undoable {
  /** e.g. "Removed Shower". */
  message: string;
  /** Sends the change. */
  commit: () => Promise<unknown>;
  /** Puts back what the screen took out. */
  undo: () => void;
}

const OFFERED_FOR = 6000;

export function useUndo(onError: (err: unknown) => void) {
  const [shown, setShown] = useState<Undoable | null>(null);
  const pending = useRef<Undoable | null>(null);
  const timer = useRef(0);
  const failed = useRef(onError);
  failed.current = onError;

  /** Sends what's waiting, if anything; resolves once it's sent. */
  async function flush() {
    const p = pending.current;
    if (!p) return;
    pending.current = null;
    clearTimeout(timer.current);
    setShown(null);
    try {
      await p.commit();
    } catch (err) {
      failed.current(err);
    }
  }

  function offer(next: Undoable) {
    void flush(); // the one before goes through
    pending.current = next;
    setShown(next);
    timer.current = window.setTimeout(flush, OFFERED_FOR);
  }

  function undo() {
    const p = pending.current;
    if (!p) return;
    pending.current = null;
    clearTimeout(timer.current);
    setShown(null);
    p.undo();
  }

  // Leaving the page: it goes through.
  useEffect(
    () => () => {
      void flush();
    },
    [],
  );

  return { shown, offer, undo, flush };
}

/**
 * What's shown, kept a moment after it's gone so it can animate away:
 * leaving is true in that moment.
 */
export function useLinger<T>(value: T | null, ms = 160): { item: T | null; leaving: boolean } {
  const [kept, setKept] = useState(value);
  useEffect(() => {
    if (value) {
      setKept(value);
      return;
    }
    const timer = setTimeout(() => setKept(null), ms);
    return () => clearTimeout(timer);
  }, [value, ms]);
  return { item: value ?? kept, leaving: !value && kept !== null };
}
