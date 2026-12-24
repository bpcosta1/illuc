import { useEffect, useRef } from "react";
import { useAuth } from "../lib/auth";
import { LogOutIcon, MoreIcon } from "./Icons";

export function UserMenu({ onSettings }: { onSettings: () => void }) {
  const { user, signOut } = useAuth();
  const menu = useRef<HTMLDetailsElement>(null);
  const name = user?.displayName || user?.username || "Account";

  useEffect(() => {
    const handlePointerDown = (event: PointerEvent) => {
      if (!menu.current?.open) return;
      if (event.target instanceof Node && !menu.current.contains(event.target)) {
        menu.current.open = false;
      }
    };
    document.addEventListener("pointerdown", handlePointerDown);
    return () => document.removeEventListener("pointerdown", handlePointerDown);
  }, []);

  return (
    <div className="user-menu">
      <details className="account-menu" ref={menu}
        onBlur={event => {
          if (!event.currentTarget.contains(event.relatedTarget)) event.currentTarget.open = false;
        }}
        onKeyDown={event => {
          if (event.key === "Escape") {
            event.currentTarget.open = false;
            event.currentTarget.querySelector("summary")?.focus();
          }
        }}>
        <summary role="button" aria-label="Account menu">
          <span className="account-avatar" aria-hidden="true">{name.trim().split(/\s+/).slice(0, 2).map(word => word[0]).join("").toUpperCase()}</span>
          <strong title={name}>{name}</strong>
          <MoreIcon />
        </summary>
        <div className="account-menu-panel">
          <button type="button" onClick={() => { if (menu.current) menu.current.open = false; onSettings(); }}>
            <svg width="18" height="18" viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="1.8" aria-hidden="true">
              <path d="M3 7h4m5 0h9M3 17h9m5 0h4"/><circle cx="9.5" cy="7" r="2.5"/><circle cx="14.5" cy="17" r="2.5"/>
            </svg>Settings
          </button>
          <button type="button" onClick={() => void signOut()}><LogOutIcon size={18} />Sign out</button>
        </div>
      </details>
    </div>
  );
}
