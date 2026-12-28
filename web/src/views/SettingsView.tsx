import { useCallback, useEffect, useRef, useState } from "react";
import apple from "../assets/directions/apple-maps.webp";
import google from "../assets/directions/google-maps.webp";
import osm from "../assets/directions/openstreetmap.png";
import waze from "../assets/directions/waze.webp";
import iconUrl from "@assets/icon.svg";
import type { SessionInfo } from "../api/types";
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
import "../styles/settings.css";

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

export function SettingsView({ onHome }: { onHome: () => void }) {
  const [section, setSection] = useState<SettingsSection>("Account");
  const [sessions, setSessions] = useState<SessionInfo[] | null>(null);
  const [adminSummary, setAdminSummary] = useState<AdminSummary | null>(null);
  const scrollRef = useRef<HTMLElement>(null);
  const { serverInfo, isAdmin } = useAuth();
  const {
    preference, resolved, setPreference, reduceTransparency, setReduceTransparency,
    directionsProvider, setDirectionsProvider,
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

  return (
    <div className="settings-shell">
      <header className="index-header">
        <a
          href="/"
          className="index-brand"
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

      <main id="main-content" className="settings-page" ref={scrollRef}>
        <div className="settings-container">
          <button type="button" className="settings-back" onClick={onHome}>
            <ArrowLeftIcon size={17} />
            <span>All trips</span>
          </button>

          <div className="settings-layout">
            <aside className="settings-sidebar">
              <h1 className="settings-title">Settings</h1>
              <div
                className="settings-tabs"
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
                      ? <span>Maps<span className="settings-tab-suffix"> &amp; directions</span></span>
                      : name}
                  </button>
                ))}
              </div>
            </aside>

            <section
              role="tabpanel"
              id="settings-panel"
              aria-labelledby={tabId(section)}
              className="settings-panel"
            >
              <h2 className="settings-panel-title">{section}</h2>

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
                <div className="settings-content">
                  <section className="settings-card" aria-label="Theme">
                    <div className="settings-card-header">
                      <div>
                        <h3 className="settings-card-heading">Theme</h3>
                        <p className="settings-card-subcopy">
                          Applies to this browser. System follows your device.
                        </p>
                      </div>
                      <span className="settings-chip">{themeBadge}</span>
                    </div>
                    <div className="theme-choices" role="group" aria-label="Theme">
                      {themes.map(([value, name, Icon]) => (
                        <button
                          type="button"
                          key={value}
                          aria-pressed={preference === value}
                          onClick={() => setPreference(value)}
                        >
                          <span className={`theme-swatch ${value}`} aria-hidden="true">
                            <i />
                            <i />
                            <i />
                          </span>
                          <span>
                            <Icon size={17} />
                            {name}
                            {preference === value && <CheckIcon size={16} />}
                          </span>
                        </button>
                      ))}
                    </div>
                  </section>

                  <button
                    className="settings-card transparency-setting"
                    type="button"
                    role="switch"
                    aria-checked={reduceTransparency}
                    aria-labelledby="transparency-title"
                    aria-describedby="transparency-description"
                    onClick={() => setReduceTransparency(!reduceTransparency)}
                  >
                    <span>
                      <span className="settings-card-heading" id="transparency-title">Reduce transparency</span>
                      <span className="settings-card-subcopy" id="transparency-description">
                        Use solid backgrounds for floating controls and menus.
                      </span>
                    </span>
                    <span className="settings-switch-track" />
                  </button>
                </div>
              )}

              {section === "Maps & directions" && (
                <div className="settings-content">
                  <MapAppearanceSettings />

                  <section className="settings-card directions-card" aria-label="Directions">
                    <div className="settings-card-header">
                      <div>
                        <h3 className="settings-card-heading">Open directions in</h3>
                        <p className="settings-card-subcopy">
                          Choose the app that opens when you select Directions.
                        </p>
                      </div>
                    </div>
                    <div
                      className="directions-provider-choices"
                      role="group"
                      aria-label="Preferred directions app"
                    >
                      {DIRECTIONS_PROVIDERS.map((option) => {
                        const selected = directionsProvider === option.id;
                        return (
                          <button
                            key={option.id}
                            type="button"
                            className="directions-provider-choice"
                            title={option.description}
                            aria-pressed={selected}
                            onClick={() => setDirectionsProvider(option.id)}
                          >
                            <img src={providerIcons[option.id]} width={28} height={28} alt="" />
                            {option.label}
                            {selected && <CheckIcon size={16} />}
                          </button>
                        );
                      })}
                    </div>
                  </section>
                </div>
              )}

              {section === "Instance" && (
                <div className="settings-content">
                  <section className="settings-card settings-summary-card" aria-label="Instance overview">
                    <span className="settings-art settings-art--server" aria-hidden="true">
                      <ServerIcon />
                    </span>
                    <div className="settings-summary-copy">
                      <h3>{serverName}</h3>
                      <p>{serverMeta}</p>
                    </div>
                    <div className="settings-summary-meta">
                      <span className="settings-chip">
                        {isAdmin ? "Administrator" : "Member"}
                      </span>
                      {serverInfo?.registrationMode === "invite_only" && (
                        <span className="settings-chip settings-chip--subtle">Invite only</span>
                      )}
                      {isAdmin && adminSummary && (
                        <span className="settings-chip settings-chip--subtle tabular">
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
                    <section className="settings-card settings-card--list" aria-label="Instance details">
                      <ul className="settings-list">
                        <li className="settings-row">
                          <span className="settings-symbol" aria-hidden="true">
                            <ServerIcon size={20} />
                          </span>
                          <div className="settings-row-body">
                            <h4 className="settings-row-title">Server</h4>
                            <p className="settings-row-desc">
                              {serverName}
                              {serverInfo?.version ? ` v${serverInfo.version}` : ""} on{" "}
                              {window.location.host}
                            </p>
                          </div>
                        </li>
                        <li className="settings-row">
                          <span className="settings-symbol" aria-hidden="true">
                            <ShieldIcon size={20} />
                          </span>
                          <div className="settings-row-body">
                            <h4 className="settings-row-title">Account access</h4>
                            <p className="settings-row-desc">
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
