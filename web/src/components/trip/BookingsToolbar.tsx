import { useEffect, useRef, useState } from "react";
import { PlusIcon } from "../Icons";
import { BOOKING_ADD_OPTIONS, type BookingAddKind } from "./bookingsEntryPoints";
import type { BookingsFilter } from "./bookingsModel";

const FILTER_OPTIONS: ReadonlyArray<{ id: BookingsFilter; label: string }> = [
  { id: "all", label: "All" },
  { id: "mine", label: "Mine" },
];

interface BookingsToolbarProps {
  offerMineFilter: boolean;
  canManageBookings: boolean;
  online: boolean;
  filter: BookingsFilter;
  ticketsSupported: boolean;
  onSelectFilter: (filter: BookingsFilter) => void;
  onAdd: (kind: BookingAddKind) => void;
}

export function BookingsToolbar({
  offerMineFilter, canManageBookings, online, filter, ticketsSupported, onSelectFilter, onAdd,
}: BookingsToolbarProps) {
  const [addMenuOpen, setAddMenuOpen] = useState(false);
  const addMenuRef = useRef<HTMLDivElement>(null);
  const addButtonRef = useRef<HTMLButtonElement>(null);

  useEffect(() => {
    if (!addMenuOpen) return;
    const items = Array.from(addMenuRef.current?.querySelectorAll<HTMLButtonElement>('[role="menuitem"]') ?? []);
    items[0]?.focus();
    const onPointerDown = (event: PointerEvent) => {
      if (addMenuRef.current && !addMenuRef.current.contains(event.target as Node)) {
        setAddMenuOpen(false);
      }
    };
    const onKeyDown = (event: KeyboardEvent) => {
      if (event.key === "Escape") {
        event.preventDefault();
        setAddMenuOpen(false);
        addButtonRef.current?.focus();
        return;
      }
      if (!addMenuRef.current?.contains(document.activeElement) || items.length === 0) return;
      const activeIndex = items.findIndex((item) => item === document.activeElement);
      const destination = {
        ArrowDown: (activeIndex + 1) % items.length,
        ArrowUp: (activeIndex + items.length - 1) % items.length,
        Home: 0,
        End: items.length - 1,
      };
      if (Object.hasOwn(destination, event.key)) {
        event.preventDefault();
        items[destination[event.key as keyof typeof destination]]?.focus();
      }
    };
    document.addEventListener("pointerdown", onPointerDown);
    document.addEventListener("keydown", onKeyDown);
    return () => {
      document.removeEventListener("pointerdown", onPointerDown);
      document.removeEventListener("keydown", onKeyDown);
    };
  }, [addMenuOpen]);

  const availableAddOptions = BOOKING_ADD_OPTIONS.filter(
    (option) => option.kind !== "file_link" || ticketsSupported,
  );

  const handleAddAction = (kind: BookingAddKind) => {
    setAddMenuOpen(false);
    addButtonRef.current?.focus();
    onAdd(kind);
  };

  if (!offerMineFilter && !canManageBookings) return null;
  return (
    <div className="flex flex-wrap items-center justify-between gap-3">
      {offerMineFilter ? (
        <div className="flex flex-wrap items-center gap-2" role="group" aria-label="Filter bookings">
          {FILTER_OPTIONS.map((option) => {
            const active = filter === option.id;
            return (
              <button
                key={option.id}
                type="button"
                className={`inline-flex min-h-[38px] items-center justify-center gap-1.5 rounded-pill border border-solid border-transparent px-4 py-0 text-[0.875rem] font-semibold whitespace-nowrap [transition:background-color_var(--transition-fast),color_var(--transition-fast)] ${
                  active ? "bg-action text-on-action" : "bg-surface-subtle text-text-primary [&:hover]:bg-selected"
                }`}
                aria-pressed={active}
                onClick={() => onSelectFilter(option.id)}
              >
                {option.label}
              </button>
            );
          })}
        </div>
      ) : (
        <span />
      )}

      {canManageBookings && (
        <div className="relative ml-auto" ref={addMenuRef}>
          <button
            ref={addButtonRef}
            type="button"
            className="inline-flex min-h-11 items-center justify-center gap-2 rounded-pill border border-solid border-transparent bg-action px-5 py-0 text-[0.9375rem] font-semibold whitespace-nowrap text-on-action [transition:background-color_var(--transition-fast),opacity_var(--transition-fast)] [&:hover:not(:disabled)]:bg-action-hover disabled:cursor-not-allowed disabled:opacity-45"
            aria-haspopup="menu"
            aria-expanded={addMenuOpen}
            onClick={() => setAddMenuOpen((prev) => !prev)}
            disabled={!online}
          >
            <PlusIcon size={17} />
            <span>Add</span>
          </button>
          {addMenuOpen && (
            <div className="absolute top-[calc(100%+8px)] right-0 z-45 flex w-[min(300px,calc(100vw-28px))] flex-col gap-0.5 rounded-2xl border border-solid border-divider bg-surface p-1.5 shadow-dialog" role="menu" aria-label="Add to Bookings">
              {availableAddOptions.map((option) => (
                <button
                  key={option.kind}
                  type="button"
                  role="menuitem"
                  className="flex min-h-12 w-full cursor-pointer flex-col items-start gap-0.5 rounded-xl border-0 bg-transparent px-3 py-2.5 text-left text-text-primary [transition:background-color_var(--transition-fast)] [&:hover]:bg-surface-subtle focus-visible:bg-surface-subtle"
                  onClick={() => handleAddAction(option.kind)}
                >
                  <span className="text-[0.9375rem] font-semibold text-text-primary">{option.label}</span>
                  <span className="text-[0.8125rem] leading-[1.35] text-text-secondary">{option.description}</span>
                </button>
              ))}
            </div>
          )}
        </div>
      )}
    </div>
  );
}
