import { useCallback, useEffect, useRef, useState } from "react";
import apple from "../assets/directions/apple-maps.webp";
import google from "../assets/directions/google-maps.webp";
import osm from "../assets/directions/openstreetmap.png";
import waze from "../assets/directions/waze.webp";
import iconUrl from "@assets/icon.svg";
import type { SessionInfo } from "../api/types";
import { indexBrandClass, indexHeaderClass } from "../components/uiClasses";
import { AccountSettings } from "../components/AccountSettings";
import { AdminSettings } from "../components/AdminSettings";
import {
  ArrowLeftIcon,
  CheckIcon,
  ContrastIcon,
  DevicesIcon,
  MapIcon,
  MoonIcon,
  ServerIcon,
  ShieldIcon,
  SunIcon,
  UserIcon,
} from "../components/Icons";
import { MapAppearanceSettings } from "../components/maps/MapAppearanceSettings";
import { SessionsSettings } from "../components/SessionsSettings";
import { UserMenu } from "../components/UserMenu";
import { useAuth } from "../lib/auth";
import { DIRECTIONS_PROVIDERS } from "../lib/directions";
import type { AdminSummary, SettingsSection } from "../lib/settingsHelpers";
import { useTheme } from "../lib/theme";
import {
  settingsCardClass,
  settingsCardDescriptionClass,
  settingsCardHeadingClass,
  settingsChipClass,
  settingsListCardClass,
  settingsMutedChipClass,
  settingsRowClass,
  settingsRowDescriptionClass,
  settingsRowTitleClass,
  settingsSwitchTrackClass,
  settingsSymbolClass,
} from "../components/settingsClasses";

const themePreviewClass =
  "grid gap-2 px-[14%] py-5 rounded-[9px] border border-solid border-[rgba(136,136,136,0.22)] " +
  "[@media_(max-width:_760px)]:py-3.5 [@media_(max-width:_760px)]:gap-1.5";

const themePreviews = {
  light: "bg-[#eeeeee] text-[#141414]",
  dark: "bg-[#202020] text-white",
  system: "[background:linear-gradient(112deg,#eeeeee_50%,#202020_50%)] text-[#141414] [&>i+i]:bg-[#888888]",
};

const providerIcons = { apple, google, osm, waze };
const tabId = (name: SettingsSection) => "settings-" + name.replace(" & ", "-");

const sections = [
  ["Account", UserIcon],
  ["Devices", DevicesIcon],
  ["Appearance", ContrastIcon],
  ["Maps & directions", MapIcon],
  ["Instance", ShieldIcon],
] as const;

const themes = [
  ["system", "System", ContrastIcon],
  ["light", "Light", SunIcon],
  ["dark", "Dark", MoonIcon],
] as const;

const temperatureUnits = [
  ["auto", "Auto"],
  ["celsius", "Celsius (°C)"],
  ["fahrenheit", "Fahrenheit (°F)"],
] as const;

export function SettingsView({ onHome }: { onHome: () => void }) {
  const [section, setSection] = useState<SettingsSection>("Account");
  const [sessions, setSessions] = useState<SessionInfo[] | null>(null);
  const [adminSummary, setAdminSummary] = useState<AdminSummary | null>(null);
  const scrollRef = useRef<HTMLElement>(null);
  const { serverInfo, isAdmin } = useAuth();
  const {
    preference, resolved, setPreference, reduceTransparency, setReduceTransparency,
    directionsProvider, setDirectionsProvider,
    temperatureUnit, resolvedTemperatureUnit, setTemperatureUnit,
  } = useTheme();

  useEffect(() => {
    scrollRef.current?.scrollTo({ top: 0 });
  }, [section]);

  function openSection(next: SettingsSection) {
    setSection(next);
    document.getElementById(tabId(next))?.focus();
  }

  const handlePasswordChanged = useCallback(() => {
    setSessions((prev) => (prev ? prev.filter((item) => item.current) : prev));
  }, []);

  const serverName = serverInfo?.name || "Illuc";
  const serverMeta = [
    window.location.host,
    serverInfo?.version ? `v${serverInfo.version}` : null,
  ]
    .filter(Boolean)
    .join(" · ");

  const themeBadge =
    preference === "system"
      ? `Following device (${resolved === "dark" ? "Dark" : "Light"})`
      : `${resolved === "dark" ? "Dark" : "Light"} active`;

  const resolvedUnitSymbol = resolvedTemperatureUnit === "fahrenheit" ? "°F" : "°C";
  const temperatureUnitBadge =
    temperatureUnit === "auto"
      ? `Auto (${resolvedUnitSymbol})`
      : `${resolvedTemperatureUnit === "fahrenheit" ? "Fahrenheit" : "Celsius"} (${resolvedUnitSymbol})`;

  return (
    <div className="min-h-dvh flex flex-col bg-canvas min-[761px]:h-dvh min-[761px]:overflow-hidden">
      <header className={indexHeaderClass}>
        <a
          href="/"
          className={indexBrandClass}
          aria-label="Illuc home"
          onClick={(event) => {
            if (
              event.button === 0 &&
              !event.ctrlKey &&
              !event.metaKey &&
              !event.shiftKey &&
              !event.altKey
            ) {
              event.preventDefault();
              onHome();
            }
          }}
        >
          <img src={iconUrl} alt="" width={36} height={36} />
          Illuc
        </a>
        <UserMenu onSettings={() => setSection("Account")} />
      </header>

      <main id="main-content" className="flex-1 min-h-0 w-full min-[761px]:overflow-y-auto min-[761px]:overscroll-contain" ref={scrollRef}>
        <div className="w-full max-w-[calc(1100px_+_2*var(--gutter))] mx-auto my-0 px-[var(--gutter)] pt-6 pb-18 [@media_(max-width:_760px)]:pt-4 [@media_(max-width:_760px)]:pb-16">
          <button type="button" className="inline-flex items-center gap-2 min-h-9 pt-0 pr-1 pb-0 pl-0 mx-0 mt-0 mb-2.5
                                  border-0 rounded-lg bg-transparent text-text-secondary text-[0.875rem] font-medium
                                  [&:hover]:text-text-primary [&:hover]:underline [@media_(max-width:_760px)]:mb-1.5" onClick={onHome}>
            <ArrowLeftIcon size={17} />
            <span>All trips</span>
          </button>

          <div className="grid grid-cols-[224px_minmax(0,1fr)] gap-[clamp(36px,5vw,80px)] items-start
                 min-[761px]:max-[961px]:grid-cols-[196px_minmax(0,1fr)] min-[761px]:max-[961px]:gap-7
                 [@media_(max-width:_760px)]:block">
            <aside className="min-w-0 min-[761px]:sticky min-[761px]:top-7">
              <h1 className="mx-0 mt-0 mb-5.5 text-[clamp(2.15rem,3.4vw,2.75rem)] font-[730] tracking-[-0.04em]
                    leading-[1.12] text-text-primary [@media_(max-width:_760px)]:text-[2.125rem]
                    [@media_(max-width:_760px)]:mx-0 [@media_(max-width:_760px)]:mt-0
                    [@media_(max-width:_760px)]:mb-4.5">Settings</h1>
              <div
                className="flex flex-col gap-1.5 [@media_(max-width:_760px)]:grid
                  [@media_(max-width:_760px)]:grid-cols-[1fr_1fr_1.35fr_.8fr_1fr] [@media_(max-width:_760px)]:gap-0.5
                  [@media_(max-width:_760px)]:mb-6"
                role="tablist"
                aria-label="Settings"
                onKeyDown={(event) => {
                  const tabs = Array.from(event.currentTarget.querySelectorAll("button"));
                  const currentIndex = tabs.indexOf(event.target as HTMLButtonElement);
                  if (currentIndex === -1) return;
                  let nextIndex: number | null = null;
                  if (event.key === "ArrowDown" || event.key === "ArrowRight") {
                    nextIndex = (currentIndex + 1) % tabs.length;
                  } else if (event.key === "ArrowUp" || event.key === "ArrowLeft") {
                    nextIndex = (currentIndex - 1 + tabs.length) % tabs.length;
                  } else if (event.key === "Home") {
                    nextIndex = 0;
                  } else if (event.key === "End") {
                    nextIndex = tabs.length - 1;
                  }
                  if (nextIndex === null) return;
                  event.preventDefault();
                  const next = tabs[nextIndex];
                  next?.focus();
                  next?.click();
                }}
              >
                {sections.map(([name, Icon]) => (
                  <button
                    key={name}
                    id={tabId(name)}
                    className="press-feedback flex items-center justify-start gap-3 min-h-12 px-4 py-0 border-0 rounded-xl bg-transparent
                      text-text-primary text-[0.9375rem] font-[550] text-left [@media_(max-width:_760px)]:flex-col
                      [@media_(max-width:_760px)]:justify-center [@media_(max-width:_760px)]:gap-[5px]
                      [@media_(max-width:_760px)]:min-h-15 [@media_(max-width:_760px)]:px-0
                      [@media_(max-width:_760px)]:py-2
                      [@media_(max-width:_760px)]:text-[clamp(.6875rem,3.2vw,.75rem)]
                      [@media_(max-width:_760px)]:text-center [&:hover]:bg-surface-subtle aria-selected:bg-action
                      aria-selected:text-on-action aria-selected:[&:hover]:bg-action
                      aria-selected:[&:hover]:text-on-action"
                    aria-label={name}
                    type="button"
                    role="tab"
                    aria-selected={section === name}
                    aria-controls="settings-panel"
                    tabIndex={section === name ? 0 : -1}
                    onClick={() => setSection(name)}
                  >
                    <Icon size={19} />
                    {name === "Maps & directions"
                      ? <span>Maps<span className="[@media_(max-width:_760px)]:hidden"> &amp; directions</span></span>
                      : name}
                  </button>
                ))}
              </div>
            </aside>

            <section
              role="tabpanel"
              id="settings-panel"
              aria-labelledby={tabId(section)}
              className="min-w-0"
            >
              <h2 className="mx-0 mt-1.5 mb-5 text-[1.875rem] font-bold tracking-[-0.035em] leading-[1.18] text-text-primary
                    [@media_(max-width:_760px)]:sr-only">{section}</h2>

              {section === "Account" && (
                <AccountSettings
                  sessions={sessions}
                  onOpenSection={openSection}
                  onPasswordChanged={handlePasswordChanged}
                />
              )}

              {section === "Devices" && (
                <SessionsSettings
                  initialSessions={sessions}
                  onSessionsChange={setSessions}
                />
              )}

              {section === "Appearance" && (
                <div className="flex flex-col gap-5">
                  <section className={settingsCardClass} aria-label="Theme">
                    <div className="flex items-start justify-between gap-4 flex-wrap">
                      <div>
                        <h3 className={settingsCardHeadingClass}>Theme</h3>
                        <p className={settingsCardDescriptionClass}>
                          Applies to this browser. System follows your device.
                        </p>
                      </div>
                      <span className={settingsChipClass}>{themeBadge}</span>
                    </div>
                    <div className="grid grid-cols-3 gap-3 mt-4.5 [@media_(max-width:_760px)]:gap-2" role="group" aria-label="Theme">
                      {themes.map(([value, name, Icon]) => (
                        <button
                          type="button"
                          key={value}
                          aria-pressed={preference === value}
                          className="press-feedback relative flex min-w-0 flex-col items-stretch gap-2.5 px-[9px] pt-[9px] pb-[13px] border border-solid
                            border-divider rounded-2xl bg-transparent text-inherit
                            [@media_(max-width:_760px)]:px-[7px] [@media_(max-width:_760px)]:pt-[7px]
                            [@media_(max-width:_760px)]:pb-[11px] [@media_(max-width:_760px)]:rounded-[14px]
                            [@media_(max-width:_760px)]:gap-2 [&:hover:not([aria-pressed=true])]:border-text-secondary
                            aria-pressed:border-action aria-pressed:[box-shadow:inset_0_0_0_1px_var(--color-action)]"
                          onClick={() => setPreference(value)}
                        >
                          <span
                            className={`${themePreviewClass} ${themePreviews[value]}`}
                            aria-hidden="true"
                          >
                            <i className="block w-[46%] h-2 rounded-[6px] bg-current" />
                            <i className="block w-full h-1.5 rounded-[6px] bg-current opacity-[0.45]" />
                            <i className="block w-full h-1.5 rounded-[6px] bg-current opacity-[0.45]" />
                          </span>
                          <span className="flex items-center gap-2 px-[5px] pt-0.5 pb-0 text-[0.9rem] font-semibold
                                  [@media_(max-width:_760px)]:justify-center
                                  [@media_(max-width:_760px)]:text-[0.8125rem] [@media_(max-width:_760px)]:gap-[5px]
                                  [@media_(max-width:_760px)]:px-0.5 [@media_(max-width:_760px)]:py-0">
                            <Icon size={17} className="[@media_(max-width:_760px)]:hidden" />
                            {name}
                            {preference === value && <CheckIcon size={16} className="ml-auto shrink-0 max-[960px]:absolute max-[960px]:top-1 max-[960px]:right-1 max-[960px]:size-5 max-[960px]:rounded-full max-[960px]:bg-action max-[960px]:p-0.5 max-[960px]:text-on-action" />}
                          </span>
                        </button>
                      ))}
                    </div>
                  </section>

                  <button
                    className={`${settingsCardClass} flex items-center justify-between gap-4 text-left transition-colors [&:hover]:border-text-secondary group/settings-switch`}
                    type="button"
                    role="switch"
                    aria-checked={reduceTransparency}
                    aria-labelledby="transparency-title"
                    aria-describedby="transparency-description"
                    onClick={() => setReduceTransparency(!reduceTransparency)}
                  >
                    <span>
                      <span className={settingsCardHeadingClass} id="transparency-title">Reduce transparency</span>
                      <span className="block mx-0 mt-1 mb-0 text-[0.875rem] leading-[1.5] text-text-secondary" id="transparency-description">
                        Use solid backgrounds for floating controls and menus.
                      </span>
                    </span>
                    <span className={settingsSwitchTrackClass} />
                  </button>

                  <section className={settingsCardClass} aria-label="Temperature units">
                    <div className="flex items-start justify-between gap-4 flex-wrap">
                      <div>
                        <h3 className={settingsCardHeadingClass}>Temperature units</h3>
                        <p className={settingsCardDescriptionClass}>
                          Applies to this browser. Auto follows your locale.
                        </p>
                      </div>
                      <span className={settingsChipClass}>{temperatureUnitBadge}</span>
                    </div>
                    <div
                      className="grid grid-cols-3 gap-2.5 mt-4.5 [@media_(max-width:_560px)]:grid-cols-1"
                      role="group"
                      aria-label="Temperature units"
                    >
                      {temperatureUnits.map(([value, name]) => {
                        const selected = temperatureUnit === value;
                        return (
                          <button
                            key={value}
                            type="button"
                            aria-pressed={selected}
                            className="press-feedback flex items-center justify-between gap-2 min-h-12 px-3.5 py-2.5 border border-solid
                              border-divider rounded-[14px] bg-surface text-text-primary text-[0.875rem] font-semibold
                              [&:hover:not([aria-pressed=true])]:bg-surface-subtle [&:hover:not([aria-pressed=true])]:border-text-secondary
                              aria-pressed:border-action aria-pressed:bg-selected"
                            onClick={() => setTemperatureUnit(value)}
                          >
                            <span>{name}</span>
                            {selected && <CheckIcon size={16} className="flex-none" />}
                          </button>
                        );
                      })}
                    </div>
                  </section>
                </div>
              )}

              {section === "Maps & directions" && (
                <div className="flex flex-col gap-5">
                  <MapAppearanceSettings />

                  <section className={`${settingsCardClass} @container`} aria-label="Directions">
                    <div className="flex items-start justify-between gap-4 flex-wrap">
                      <div>
                        <h3 className={settingsCardHeadingClass}>Open directions in</h3>
                        <p className={settingsCardDescriptionClass}>
                          Choose the app that opens when you select Directions.
                        </p>
                      </div>
                    </div>
                    <div
                      className="grid grid-cols-4 gap-2.5 mt-4 @max-[705px]:grid-cols-2 @max-[355px]:grid-cols-1"
                      role="group"
                      aria-label="Preferred directions app"
                    >
                      {DIRECTIONS_PROVIDERS.map((option) => {
                        const selected = directionsProvider === option.id;
                        return (
                          <button
                            key={option.id}
                            type="button"
                            className="press-feedback flex items-center gap-2 min-h-14 p-2.5 border border-solid border-divider
                              rounded-[14px] bg-surface text-text-primary text-left text-[.8125rem] font-semibold
                              [&:hover]:bg-surface-subtle aria-pressed:border-action"
                            title={option.description}
                            aria-pressed={selected}
                            onClick={() => setDirectionsProvider(option.id)}
                          >
                            <img className="rounded-[6px]" src={providerIcons[option.id]} width={28} height={28} alt="" />
                            {option.label}
                            {selected && <CheckIcon size={16} className="ml-auto flex-none" />}
                          </button>
                        );
                      })}
                    </div>
                  </section>
                </div>
              )}

              {section === "Instance" && (
                <div className="flex flex-col gap-5">
                  <section className={`${settingsCardClass} flex items-center gap-5 flex-wrap [@media_(max-width:_760px)]:gap-3.5`} aria-label="Instance overview">
                    <span className="flex items-end h-12 flex-none text-text-primary" aria-hidden="true">
                      <ServerIcon className="w-11.5 h-11.5 stroke-[1.35]" />
                    </span>
                    <div className="flex-1 min-w-45">
                      <h3 className="m-0 text-[1.3125rem] font-[660] tracking-[-0.038em] leading-[1.22] wrap-anywhere">{serverName}</h3>
                      <p className="mx-0 mt-1 mb-0 text-[0.875rem] text-text-secondary leading-[1.48] wrap-anywhere">{serverMeta}</p>
                    </div>
                    <div className="flex items-center gap-2 flex-wrap">
                      <span className={settingsChipClass}>
                        {isAdmin ? "Administrator" : "Member"}
                      </span>
                      {serverInfo?.registrationMode === "invite_only" && (
                        <span className={settingsMutedChipClass}>Invite only</span>
                      )}
                      {isAdmin && adminSummary && (
                        <span className={`${settingsMutedChipClass} tabular-nums`}>
                          {adminSummary.userCount}{" "}
                          {adminSummary.userCount === 1 ? "account" : "accounts"}
                          {adminSummary.pendingInviteCount > 0
                            ? ` · ${adminSummary.pendingInviteCount} pending`
                            : ""}
                        </span>
                      )}
                    </div>
                  </section>

                  {isAdmin ? (
                    <AdminSettings onSummaryChange={setAdminSummary} />
                  ) : (
                    <section className={settingsListCardClass} aria-label="Instance details">
                      <ul className="list-none m-0 p-0 [&>li+li]:border-t [&>li+li]:[border-top-style:solid] [&>li+li]:border-t-divider">
                        <li className={settingsRowClass}>
                          <span className={settingsSymbolClass} aria-hidden="true">
                            <ServerIcon size={20} />
                          </span>
                          <div className="block flex-1 min-w-0 [@media_(max-width:_760px)]:min-w-35">
                            <h4 className={settingsRowTitleClass}>Server</h4>
                            <p className={settingsRowDescriptionClass}>
                              {serverName}
                              {serverInfo?.version ? ` v${serverInfo.version}` : ""} on{" "}
                              {window.location.host}
                            </p>
                          </div>
                        </li>
                        <li className={settingsRowClass}>
                          <span className={settingsSymbolClass} aria-hidden="true">
                            <ShieldIcon size={20} />
                          </span>
                          <div className="block flex-1 min-w-0 [@media_(max-width:_760px)]:min-w-35">
                            <h4 className={settingsRowTitleClass}>Account access</h4>
                            <p className={settingsRowDescriptionClass}>
                              {serverInfo?.registrationMode === "invite_only"
                                ? "Invite-only instance. Administrators manage accounts and registration links."
                                : "Managed by your instance administrator."}
                            </p>
                          </div>
                        </li>
                      </ul>
                    </section>
                  )}
                </div>
              )}
            </section>
          </div>
        </div>
      </main>
    </div>
  );
}
