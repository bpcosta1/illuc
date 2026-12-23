import {
  useEffect,
  useId,
  useLayoutEffect,
  useMemo,
  useRef,
  useState,
  type CSSProperties,
  type KeyboardEvent,
} from "react";
import { createPortal } from "react-dom";
import { formatLocalDatePill, getBrowserTimeZone } from "../lib/dates";
import {
  getTimeZoneEntry,
  getTimeZoneOffsetInfo,
  resolveCanonicalTimeZone,
  searchTimeZones,
  type TimeZoneSearchResult,
} from "../lib/timezones";
import { CheckIcon, ChevronDownIcon, CloseIcon, SearchIcon } from "./Icons";

export interface TimeZoneComboboxProps {
  id: string;
  value: string;
  onChange: (nextValue: string) => void;
  referenceDate?: string | null;
  placeholder?: string;
  ariaInvalid?: boolean;
  ariaDescribedBy?: string;
  disabled?: boolean;
}

interface FloatingPosition {
  style: CSSProperties;
  placement: "bottom" | "top";
}

export function TimeZoneCombobox({
  id,
  value,
  onChange,
  referenceDate = null,
  placeholder = "Search city, country, or time zone...",
  ariaInvalid = false,
  ariaDescribedBy,
  disabled = false,
}: TimeZoneComboboxProps) {
  const listboxId = useId();
  const statusId = useId();
  const containerRef = useRef<HTMLDivElement>(null);
  const controlRef = useRef<HTMLDivElement>(null);
  const inputRef = useRef<HTMLInputElement>(null);
  const listboxRef = useRef<HTMLDivElement>(null);

  const browserZone = useMemo(() => getBrowserTimeZone(), []);
  const canonicalSelected = useMemo(() => resolveCanonicalTimeZone(value), [value]);
  const selectedEntry = useMemo(
    () => (canonicalSelected ? getTimeZoneEntry(canonicalSelected) : null),
    [canonicalSelected],
  );
  const selectedOffset = useMemo(
    () => (canonicalSelected ? getTimeZoneOffsetInfo(canonicalSelected, referenceDate) : null),
    [canonicalSelected, referenceDate],
  );

  const lastCommittedValidRef = useRef<string>(canonicalSelected ?? "");
  const lastEmittedValueRef = useRef<string>(value);
  const selectOnMouseUpRef = useRef(false);

  const [isOpen, setIsOpen] = useState(false);
  const [isEditing, setIsEditing] = useState(false);
  const [query, setQuery] = useState("");
  const [activeIndex, setActiveIndex] = useState(0);
  const [floating, setFloating] = useState<FloatingPosition | null>(null);

  const emitChange = (nextValue: string) => {
    lastEmittedValueRef.current = nextValue;
    onChange(nextValue);
  };

  // Sync when parent value changes externally (e.g. "Use current zone" or "Same as departure").
  useEffect(() => {
    if (value !== lastEmittedValueRef.current) {
      lastEmittedValueRef.current = value;
      lastCommittedValidRef.current = canonicalSelected ?? "";
      setIsEditing(false);
      setQuery("");
    }
  }, [canonicalSelected, value]);

  // If parent resets value programmatically while closed, exit editing mode cleanly.
  const committedDisplay = selectedEntry ? selectedEntry.label : value;
  const inputValue = isEditing ? query : committedDisplay;

  const effectiveSearchQuery = isEditing ? query : "";

  const results = useMemo<TimeZoneSearchResult[]>(
    () =>
      searchTimeZones(effectiveSearchQuery, {
        referenceDate,
        selectedId: canonicalSelected,
        browserZoneId: browserZone,
        limit: 60,
      }),
    [effectiveSearchQuery, referenceDate, canonicalSelected, browserZone],
  );

  const clampedActiveIndex =
    results.length === 0 ? -1 : Math.min(Math.max(activeIndex, 0), results.length - 1);

  useLayoutEffect(() => {
    if (!isOpen) return;

    const updateFloatingPosition = () => {
      const controlEl = controlRef.current;
      if (!controlEl) return;
      const rect = controlEl.getBoundingClientRect();
      const viewportW = window.innerWidth;
      const viewportH = window.innerHeight;

      // Close if input scrolled completely out of viewport.
      if (rect.bottom < 0 || rect.top > viewportH) {
        setIsOpen(false);
        return;
      }

      const gutter = 8;
      const width = Math.min(Math.max(rect.width, 280), viewportW - gutter * 2);
      const left = Math.min(
        Math.max(gutter, rect.left),
        Math.max(gutter, viewportW - width - gutter),
      );

      const spaceBelow = viewportH - rect.bottom - 12;
      const spaceAbove = rect.top - 12;
      const openAbove = spaceBelow < 220 && spaceAbove > spaceBelow;

      if (openAbove) {
        const maxHeight = Math.min(320, Math.max(150, spaceAbove));
        setFloating({
          placement: "top",
          style: {
            position: "fixed",
            left,
            bottom: viewportH - rect.top + 6,
            width,
            maxHeight,
          },
        });
      } else {
        const maxHeight = Math.min(320, Math.max(150, spaceBelow));
        setFloating({
          placement: "bottom",
          style: {
            position: "fixed",
            left,
            top: rect.bottom + 6,
            width,
            maxHeight,
          },
        });
      }
    };

    updateFloatingPosition();
    window.addEventListener("resize", updateFloatingPosition);
    window.addEventListener("scroll", updateFloatingPosition, true);
    return () => {
      window.removeEventListener("resize", updateFloatingPosition);
      window.removeEventListener("scroll", updateFloatingPosition, true);
    };
  }, [isOpen, value, results.length]);

  // Close when clicking or tapping outside both the input container and the portal listbox.
  useEffect(() => {
    if (!isOpen) return;
    const handlePointerDown = (event: PointerEvent) => {
      const target = event.target as Node | null;
      if (!target) return;
      if (containerRef.current?.contains(target)) return;
      if (listboxRef.current?.contains(target)) return;
      setIsOpen(false);
      if (isEditing && canonicalSelected) {
        lastCommittedValidRef.current = canonicalSelected;
        setIsEditing(false);
      } else if (isEditing && value === "") {
        lastCommittedValidRef.current = "";
        setIsEditing(false);
      }
    };
    document.addEventListener("pointerdown", handlePointerDown);
    return () => document.removeEventListener("pointerdown", handlePointerDown);
  }, [isOpen, isEditing, canonicalSelected, value]);

  // Keep the keyboard-highlighted option visible inside the scrollable listbox.
  useEffect(() => {
    if (!isOpen || clampedActiveIndex < 0) return;
    const activeEl = listboxRef.current?.querySelector<HTMLElement>(
      `[data-option-index="${clampedActiveIndex}"]`,
    );
    activeEl?.scrollIntoView?.({ block: "nearest" });
  }, [isOpen, clampedActiveIndex]);

  const selectOption = (ianaId: string) => {
    lastCommittedValidRef.current = ianaId;
    emitChange(ianaId);
    setQuery("");
    setIsEditing(false);
    setIsOpen(false);
    setActiveIndex(0);
    inputRef.current?.focus();
  };

  const handleClear = () => {
    lastCommittedValidRef.current = "";
    emitChange("");
    setQuery("");
    setIsEditing(true);
    setIsOpen(true);
    setActiveIndex(0);
    inputRef.current?.focus();
  };

  const handleToggle = () => {
    if (disabled) return;
    if (isOpen) {
      setIsOpen(false);
      if (isEditing && canonicalSelected) {
        lastCommittedValidRef.current = canonicalSelected;
        setIsEditing(false);
      } else if (isEditing && value === "") {
        lastCommittedValidRef.current = "";
        setIsEditing(false);
      }
    } else {
      setIsOpen(true);
      setActiveIndex(0);
      inputRef.current?.focus();
    }
  };

  const handleInputFocus = () => {
    if (disabled) return;
    setIsOpen(true);
    if (!isEditing && inputRef.current && inputRef.current.value) {
      // Select current friendly display so typing immediately replaces it cleanly.
      inputRef.current.select();
      selectOnMouseUpRef.current = true;
    }
  };

  const handleInputChange = (nextRaw: string) => {
    setIsEditing(true);
    setQuery(nextRaw);
    setIsOpen(true);
    setActiveIndex(0);

    const trimmed = nextRaw.trim();
    if (!trimmed) {
      emitChange("");
      return;
    }

    const canonical = resolveCanonicalTimeZone(trimmed);
    if (canonical) {
      emitChange(canonical);
      return;
    }

    // Keep unresolved search text in draft so submitting without picking triggers clear validation.
    emitChange(nextRaw);
  };

  const handleKeyDown = (event: KeyboardEvent<HTMLInputElement>) => {
    if (event.key === "ArrowDown") {
      event.preventDefault();
      if (!isOpen) {
        setIsOpen(true);
        setActiveIndex(0);
      } else if (results.length > 0) {
        setActiveIndex((prev) => (prev + 1) % results.length);
      }
      return;
    }

    if (event.key === "ArrowUp") {
      event.preventDefault();
      if (!isOpen) {
        setIsOpen(true);
        setActiveIndex(Math.max(0, results.length - 1));
      } else if (results.length > 0) {
        setActiveIndex((prev) => (prev - 1 + results.length) % results.length);
      }
      return;
    }

    if (event.key === "Enter" && isOpen) {
      if (clampedActiveIndex >= 0 && results[clampedActiveIndex]) {
        event.preventDefault();
        selectOption(results[clampedActiveIndex]!.entry.id);
      }
      return;
    }

    if (event.key === "Escape" && isOpen) {
      event.preventDefault();
      event.stopPropagation();
      setIsOpen(false);
      if (isEditing) {
        const restoreValue = lastCommittedValidRef.current;
        setIsEditing(false);
        setQuery("");
        if (value !== restoreValue) {
          emitChange(restoreValue);
        }
      }
      return;
    }

    if (event.key === "Tab" && isOpen) {
      setIsOpen(false);
      if (isEditing && canonicalSelected) {
        lastCommittedValidRef.current = canonicalSelected;
        setIsEditing(false);
      } else if (isEditing && value === "") {
        lastCommittedValidRef.current = "";
        setIsEditing(false);
      }
    }
  };

  const activeOptionId =
    isOpen && clampedActiveIndex >= 0 ? `${listboxId}-opt-${clampedActiveIndex}` : undefined;

  const showClear = !disabled && inputValue.length > 0;
  const referenceDateLabel = useMemo(() => {
    if (!referenceDate) return null;
    const pill = formatLocalDatePill(referenceDate);
    return pill.monthDay !== referenceDate ? pill.monthDay : null;
  }, [referenceDate]);

  const describedBy = [ariaDescribedBy, statusId].filter(Boolean).join(" ") || undefined;

  const listboxPortal =
    isOpen && typeof document !== "undefined"
      ? createPortal(
          <div
            ref={listboxRef}
            id={listboxId}
            role="listbox"
            aria-label="Time zones"
            className={`tz-listbox tz-listbox--${floating?.placement ?? "bottom"}`}
            style={
              floating?.style ?? {
                position: "fixed",
                left: 8,
                top: 8,
                width: 320,
                maxHeight: 320,
              }
            }
          >
            {results.length === 0 ? (
              <div className="tz-empty" role="status">
                No matching time zones for "{query.trim()}". Try a country, nearby major city, or
                UTC offset.
              </div>
            ) : (
              <>
                {!effectiveSearchQuery && (
                  <div className="tz-listbox-header" aria-hidden="true">
                    Popular & nearby zones - type any city or country
                  </div>
                )}
                <div className="tz-option-list">
                  {results.map((item, idx) => {
                    const isSelected = canonicalSelected === item.entry.id;
                    const isActive = idx === clampedActiveIndex;
                    return (
                      <div
                        key={item.entry.id}
                        id={`${listboxId}-opt-${idx}`}
                        role="option"
                        aria-selected={isSelected}
                        data-option-index={idx}
                        data-active={isActive ? "true" : undefined}
                        className={`tz-option${isActive ? " tz-option--active" : ""}${
                          isSelected ? " tz-option--selected" : ""
                        }`}
                        onMouseEnter={() => setActiveIndex(idx)}
                        onMouseDown={(e) => {
                          // Prevent input blur before click registers.
                          e.preventDefault();
                        }}
                        onClick={() => selectOption(item.entry.id)}
                      >
                        <div className="tz-option-main">
                          <span className="tz-option-label">{item.entry.label}</span>
                          <span className="tz-option-sub">
                            <span>{item.entry.id}</span>
                            {item.entry.regionDetail && item.entry.id !== "UTC" && (
                              <>
                                <span aria-hidden="true"> · </span>
                                <span>{item.entry.regionDetail}</span>
                              </>
                            )}
                          </span>
                        </div>
                        <div className="tz-option-aside">
                          <span className="tz-offset-pill tabular">{item.offsetLabel}</span>
                          {isSelected && (
                            <span className="tz-option-check" aria-hidden="true">
                              <CheckIcon size={16} />
                            </span>
                          )}
                        </div>
                      </div>
                    );
                  })}
                </div>
              </>
            )}
          </div>,
          document.body,
        )
      : null;

  return (
    <div ref={containerRef} className="tz-combobox">
      <div
        ref={controlRef}
        className={`tz-combobox-control${isOpen ? " tz-combobox-control--open" : ""}${
          ariaInvalid ? " tz-combobox-control--invalid" : ""
        }`}
      >
        <span className="tz-search-icon" aria-hidden="true">
          <SearchIcon size={16} />
        </span>

        <input
          ref={inputRef}
          id={id}
          type="text"
          role="combobox"
          className="tz-combobox-input"
          value={inputValue}
          onChange={(e) => handleInputChange(e.target.value)}
          onFocus={handleInputFocus}
          onMouseUp={(e) => {
            if (selectOnMouseUpRef.current) {
              selectOnMouseUpRef.current = false;
              e.preventDefault();
            }
          }}
          onClick={() => {
            if (!disabled && !isOpen) {
              setIsOpen(true);
            }
          }}
          onKeyDown={handleKeyDown}
          placeholder={placeholder}
          autoComplete="off"
          autoCorrect="off"
          autoCapitalize="off"
          spellCheck={false}
          disabled={disabled}
          aria-autocomplete="list"
          aria-expanded={isOpen}
          aria-controls={listboxId}
          aria-activedescendant={activeOptionId}
          aria-invalid={ariaInvalid}
          aria-describedby={describedBy}
        />

        {!isEditing && selectedOffset && (
          <span className="tz-inline-offset tabular" aria-hidden="true">
            {selectedOffset.offsetLabel}
          </span>
        )}

        {showClear && (
          <button
            type="button"
            className="tz-action-btn"
            aria-label="Clear time zone"
            onMouseDown={(e) => e.preventDefault()}
            onClick={handleClear}
          >
            <CloseIcon size={15} />
          </button>
        )}

        <button
          type="button"
          className={`tz-action-btn tz-chevron-btn${isOpen ? " tz-chevron-btn--open" : ""}`}
          tabIndex={-1}
          aria-label={isOpen ? "Close time zone options" : "Show time zone options"}
          aria-expanded={isOpen}
          disabled={disabled}
          onMouseDown={(e) => e.preventDefault()}
          onClick={handleToggle}
        >
          <ChevronDownIcon size={17} />
        </button>
      </div>

      {selectedEntry && selectedOffset && (
        <p className="tz-selected-caption tabular">
          <span>{selectedEntry.id}</span>
          <span aria-hidden="true"> · </span>
          <span>
            {selectedOffset.offsetLabel}
            {referenceDateLabel ? ` on ${referenceDateLabel}` : ""}
          </span>
        </p>
      )}

      <span id={statusId} className="sr-only" aria-live="polite">
        {isOpen
          ? results.length === 0
            ? "No matching time zones."
            : `${results.length} time ${results.length === 1 ? "zone" : "zones"} available.`
          : ""}
      </span>

      {listboxPortal}
    </div>
  );
}
