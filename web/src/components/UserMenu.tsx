import { useEffect, useRef } from "react";
import { useAuth } from "../lib/auth";
import { LogOutIcon, MoreIcon } from "./Icons";

const userMenuClass =
  "user-menu flex items-center gap-3 min-w-0 w-full [&_summary]:flex [&_summary]:items-center [&_summary]:gap-3 " +
  "[&_summary]:pt-1.5 [&_summary]:pr-2.5 [&_summary]:pb-1.5 [&_summary]:pl-1.5 [&_summary]:min-w-10.5 " +
  "[&_summary]:min-h-10.5 [&_summary]:rounded-[14px] [&_summary]:[transition:background-color_var(--transition-fast)] " +
  "[.index-header_&]:w-auto [.index-header_&]:max-w-[48%] [&_strong]:whitespace-nowrap [&_strong]:overflow-hidden " +
  "[&_strong]:text-ellipsis [&_strong]:text-[.95rem] [&_summary>svg]:ml-auto [&_summary>svg]:flex-none " +
  "[&_summary:hover]:bg-surface-subtle [&_[open]_summary]:bg-surface-subtle " +
  "[@media_(max-width:_760px)]:[&_strong]:hidden [@media_(max-width:_760px)]:gap-0.5 " +
  "[@media_(max-width:_760px)]:[.index-header_&_summary]:gap-1.5 " +
  "[@media_(max-width:_760px)]:[.index-header_&_summary]:pt-1 " +
  "[@media_(max-width:_760px)]:[.index-header_&_summary]:pr-2 " +
  "[@media_(max-width:_760px)]:[.index-header_&_summary]:pb-1 " +
  "[@media_(max-width:_760px)]:[.index-header_&_summary]:pl-1";

const accountAvatarClass =
  "account-avatar flex items-center bg-action text-on-action w-11 h-11 justify-center text-[.875rem] font-[650] " +
  "rounded-[50%] [.user-menu_&]:flex-none [.user-menu_&]:w-9 [.user-menu_&]:h-9 [.user-menu_&]:text-[.8rem]";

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
    <div className={userMenuClass}>
      <details
        className="relative flex-none [.user-menu_&]:flex-1 [.user-menu_&]:min-w-0 [&_>_summary]:list-none [&_>_summary]:cursor-pointer [&_>_summary::-webkit-details-marker]:hidden [&_>_summary:focus-visible]:outline-3 [&_>_summary:focus-visible]:[outline-style:solid] [&_>_summary:focus-visible]:outline-action [&_>_summary:focus-visible]:outline-offset-3"
        ref={menu}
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
          <span className={accountAvatarClass} aria-hidden="true">{name.trim().split(/\s+/).slice(0, 2).map(word => word[0]).join("").toUpperCase()}</span>
          <strong title={name}>{name}</strong>
          <MoreIcon />
        </summary>
        <div className="account-menu-panel absolute z-30 top-[calc(100%+8px)] right-0 w-max min-w-[190px] p-[5px] border border-solid border-divider rounded-[14px] bg-surface text-text-primary shadow-dialog [&_button]:flex [&_button]:items-center [&_button]:gap-2.5 [&_button]:w-full [&_button]:min-h-11 [&_button]:px-[11px] [&_button]:py-0 [&_button]:border-0 [&_button]:rounded-[9px] [&_button]:bg-transparent [&_button]:text-inherit [&_button]:text-left [&_button]:cursor-pointer [&_button:hover]:bg-surface-subtle [&_button:focus-visible]:bg-surface-subtle">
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
