import { useId, useState, type FormEvent } from "react";
import { isApiError } from "../api/client";
import type { SessionInfo } from "../api/types";
import { useAuth } from "../lib/auth";
import {
  formatThemeLabel,
  getInitials,
  mapBackgrounds,
  type SettingsSection,
} from "../lib/settingsHelpers";
import { useTheme, type ThemePreference } from "../lib/theme";
import {
  AlertIcon,
  CheckIcon,
  ChevronRightIcon,
  ContrastIcon,
  DevicesIcon,
  KeyIcon,
  MapIcon,
  ServerIcon,
  ShieldIcon,
} from "./Icons";

interface AccountSettingsProps {
  sessions?: SessionInfo[] | null;
  onOpenSection?: (section: SettingsSection) => void;
  onPasswordChanged?: () => void;
}

const miniThemes: readonly ThemePreference[] = ["system", "light", "dark"];

export function AccountSettings({
  sessions,
  onOpenSection,
  onPasswordChanged,
}: AccountSettingsProps) {
  const { api, user, session, isAdmin, serverInfo, updateUserProfile } = useAuth();
  const { preference, mapAppearance, reduceTransparency } = useTheme();
  const formId = useId();

  const [displayName, setDisplayName] = useState(user?.displayName ?? "");
  const [savingProfile, setSavingProfile] = useState(false);
  const [profileError, setProfileError] = useState<string | null>(null);
  const [profileSaved, setProfileSaved] = useState<string | null>(null);

  const [passwordOpen, setPasswordOpen] = useState(false);
  const [currentPassword, setCurrentPassword] = useState("");
  const [newPassword, setNewPassword] = useState("");
  const [confirmPassword, setConfirmPassword] = useState("");
  const [savingPassword, setSavingPassword] = useState(false);
  const [passwordError, setPasswordError] = useState<string | null>(null);
  const [passwordSaved, setPasswordSaved] = useState<string | null>(null);

  const handleProfileSubmit = async (event: FormEvent) => {
    event.preventDefault();
    setProfileError(null);
    setProfileSaved(null);
    const trimmed = displayName.trim();
    if (!trimmed) {
      setProfileError("Display name must not be blank.");
      return;
    }

    setSavingProfile(true);
    try {
      const updated = await api.updateAccount({ displayName: trimmed });
      updateUserProfile(updated);
      setDisplayName(updated.displayName);
      setProfileSaved("Profile updated.");
    } catch (error) {
      setProfileError(isApiError(error) ? error.message : "Could not update profile.");
    } finally {
      setSavingProfile(false);
    }
  };

  const handlePasswordSubmit = async (event: FormEvent) => {
    event.preventDefault();
    setPasswordError(null);
    setPasswordSaved(null);

    if (!currentPassword) {
      setPasswordError("Enter your current password.");
      return;
    }
    if (newPassword.length < 8) {
      setPasswordError("New password must be at least 8 characters.");
      return;
    }
    if (newPassword !== confirmPassword) {
      setPasswordError("New passwords do not match.");
      return;
    }

    setSavingPassword(true);
    try {
      await api.changePassword({ currentPassword, newPassword });
      setCurrentPassword("");
      setNewPassword("");
      setConfirmPassword("");
      setPasswordSaved("Password changed. All other signed-in devices were revoked.");
      onPasswordChanged?.();
    } catch (error) {
      if (isApiError(error) && error.kind === "unauthorized") {
        setPasswordError("Current password is incorrect.");
      } else {
        setPasswordError(isApiError(error) ? error.message : "Could not change password.");
      }
    } finally {
      setSavingPassword(false);
    }
  };

  const profileName = user?.displayName || user?.username || "Account";
  const avatarInitials = getInitials(displayName.trim() || profileName);
  const passwordPanelId = `${formId}-password-panel`;

  const devicesDescription = (() => {
    if (sessions) {
      if (sessions.length <= 1) {
        return "Only this browser is signed in.";
      }
      const names = sessions
        .map((item) => item.deviceName || "Unnamed device")
        .slice(0, 2)
        .join(" · ");
      const remainder = sessions.length > 2 ? ` · +${sessions.length - 2} more` : "";
      return `${sessions.length} active sessions · ${names}${remainder}`;
    }
    if (session?.deviceName) {
      return `Signed in on ${session.deviceName} · Review active sessions`;
    }
    return "Review active sessions and sign out other devices.";
  })();

  const serverName = serverInfo?.name || "Illuc";
  const serverMeta = [
    window.location.host,
    serverInfo?.version ? `v${serverInfo.version}` : null,
  ]
    .filter(Boolean)
    .join(" · ");

  return (
    <div className="settings-content">
      <section className="settings-card" aria-label="Profile">
        <div className="settings-profile">
          <span className="settings-avatar settings-avatar--lg" aria-hidden="true">
            {avatarInitials}
          </span>
          <div className="settings-profile-copy">
            <h3>{profileName}</h3>
            <p>
              @{user?.username} · {isAdmin ? "Administrator" : "Member"}
            </p>
          </div>
        </div>

        <form onSubmit={(e) => void handleProfileSubmit(e)} className="settings-inline-form" noValidate>
          <div className="field">
            <label htmlFor={`${formId}-display-name`} className="field-label">
              Display name
            </label>
            <input
              id={`${formId}-display-name`}
              type="text"
              className="input"
              value={displayName}
              onChange={(e) => setDisplayName(e.target.value)}
              maxLength={80}
              required
            />
          </div>

          <button
            type="submit"
            className="btn btn-primary btn-compact"
            disabled={savingProfile}
          >
            <span>{savingProfile ? "Saving..." : "Save profile"}</span>
          </button>
        </form>

        {profileError && (
          <div className="inline-banner inline-banner--error settings-banner-slot" role="alert">
            <AlertIcon size={18} />
            <span>{profileError}</span>
          </div>
        )}
        {profileSaved && (
          <div className="inline-banner inline-banner--info settings-banner-slot" role="status">
            <CheckIcon size={18} />
            <span>{profileSaved}</span>
          </div>
        )}
      </section>

      <div className="settings-section-block">
        <h3 className="settings-section-heading">Security</h3>
        <section className="settings-card settings-card--list" aria-label="Security">
          <div className="settings-row-group">
            <button
              type="button"
              className="settings-row settings-row--interactive"
              aria-expanded={passwordOpen}
              aria-controls={passwordPanelId}
              onClick={() => {
                setPasswordOpen((prev) => !prev);
                setPasswordError(null);
              }}
            >
              <span className="settings-symbol" aria-hidden="true">
                <KeyIcon size={20} />
              </span>
              <span className="settings-row-body">
                <span className="settings-row-title">Password</span>
                <span className="settings-row-desc">
                  {passwordOpen
                    ? "Changing your password signs you out on all other devices."
                    : passwordSaved || "Change your account password."}
                </span>
              </span>
              {passwordOpen ? (
                <span className="settings-row-toggle">Close</span>
              ) : (
                <ChevronRightIcon size={20} className="settings-chevron" />
              )}
            </button>

            {passwordOpen && (
              <div id={passwordPanelId} className="settings-disclosure-body">
                {passwordError && (
                  <div className="inline-banner inline-banner--error" role="alert">
                    <AlertIcon size={18} />
                    <span>{passwordError}</span>
                  </div>
                )}
                {passwordSaved && (
                  <div className="inline-banner inline-banner--info" role="status">
                    <CheckIcon size={18} />
                    <span>{passwordSaved}</span>
                  </div>
                )}

                <form
                  onSubmit={(e) => void handlePasswordSubmit(e)}
                  className="form-stack"
                  noValidate
                >
                  <div className="field">
                    <label htmlFor={`${formId}-current-pw`} className="field-label">
                      Current password
                    </label>
                    <input
                      id={`${formId}-current-pw`}
                      type="password"
                      className="input"
                      value={currentPassword}
                      onChange={(e) => setCurrentPassword(e.target.value)}
                      autoComplete="current-password"
                      required
                    />
                  </div>

                  <div className="settings-field-pair">
                    <div className="field">
                      <label htmlFor={`${formId}-new-pw`} className="field-label">
                        New password
                      </label>
                      <input
                        id={`${formId}-new-pw`}
                        type="password"
                        className="input"
                        value={newPassword}
                        onChange={(e) => setNewPassword(e.target.value)}
                        autoComplete="new-password"
                        placeholder="At least 8 characters"
                        minLength={8}
                        maxLength={128}
                        required
                      />
                    </div>

                    <div className="field">
                      <label htmlFor={`${formId}-confirm-pw`} className="field-label">
                        Confirm new password
                      </label>
                      <input
                        id={`${formId}-confirm-pw`}
                        type="password"
                        className="input"
                        value={confirmPassword}
                        onChange={(e) => setConfirmPassword(e.target.value)}
                        autoComplete="new-password"
                        minLength={8}
                        maxLength={128}
                        required
                      />
                    </div>
                  </div>

                  <div>
                    <button
                      type="submit"
                      className="btn btn-primary btn-compact"
                      disabled={savingPassword}
                    >
                      <span>{savingPassword ? "Updating password..." : "Update password"}</span>
                    </button>
                  </div>
                </form>
              </div>
            )}
          </div>

          <div className="settings-row-group">
            <button
              type="button"
              className="settings-row settings-row--interactive"
              onClick={() => onOpenSection?.("Devices")}
            >
              <span className="settings-symbol" aria-hidden="true">
                <DevicesIcon size={20} />
              </span>
              <span className="settings-row-body">
                <span className="settings-row-title">Devices</span>
                <span className="settings-row-desc">{devicesDescription}</span>
              </span>
              <ChevronRightIcon size={20} className="settings-chevron" />
            </button>
          </div>
        </section>
      </div>

      <div className="settings-section-block">
        <h3 className="settings-section-heading">At a glance</h3>
        <div className="settings-summary-grid">
          <button
            type="button"
            className="settings-summary-tile"
            onClick={() => onOpenSection?.("Appearance")}
          >
            <div className="settings-summary-tile-top">
              <span className="settings-summary-tile-label">
                <ContrastIcon size={18} />
                Appearance
              </span>
              <ChevronRightIcon size={18} className="settings-chevron" />
            </div>
            <div className="settings-summary-tile-body">
              <div className="settings-mini-swatches" aria-hidden="true">
                {miniThemes.map((item) => (
                  <span
                    key={item}
                    className={`settings-mini-swatch settings-mini-swatch--${item}${
                      preference === item ? " settings-mini-swatch--selected" : ""
                    }`}
                  />
                ))}
              </div>
              <h4>{formatThemeLabel(preference)} theme</h4>
              <p>{reduceTransparency ? "Reduced transparency" : "Default transparency"}</p>
            </div>
          </button>

          <button
            type="button"
            className="settings-summary-tile"
            onClick={() => onOpenSection?.("Maps & directions")}
          >
            <div className="settings-summary-tile-top">
              <span className="settings-summary-tile-label">
                <MapIcon size={18} />
                Maps &amp; directions
              </span>
              <ChevronRightIcon size={18} className="settings-chevron" />
            </div>
            <div className="settings-summary-tile-body">
              <img className="settings-mini-map" src={mapBackgrounds[mapAppearance.base]} alt="" />
              <h4>{mapAppearance.density} density</h4>
              <p>
                {mapAppearance.base} map · {mapAppearance.icons} icons
              </p>
            </div>
          </button>

          <button
            type="button"
            className="settings-summary-tile"
            onClick={() => onOpenSection?.("Instance")}
          >
            <div className="settings-summary-tile-top">
              <span className="settings-summary-tile-label">
                <ShieldIcon size={18} />
                Instance
              </span>
              <ChevronRightIcon size={18} className="settings-chevron" />
            </div>
            <div className="settings-summary-tile-body">
              <span className="settings-art settings-art--server" aria-hidden="true">
                <ServerIcon />
              </span>
              <h4>{serverName}</h4>
              <p>{serverMeta}</p>
            </div>
          </button>
        </div>
      </div>
    </div>
  );
}
