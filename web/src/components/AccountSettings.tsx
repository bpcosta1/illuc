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
import {
  settingsCardClass,
  settingsListCardClass,
  settingsRowClass,
  settingsRowDescriptionClass,
  settingsRowTitleClass,
  settingsSymbolClass,
} from "./settingsClasses";
import {
  btnClass,
  fieldClass,
  fieldLabelClass,
  formStackClass,
  inlineBannerClass,
  inputClass,
} from "./uiClasses";

const summaryTileClass =
  "[@container_(max-width:_700px)]:min-h-0 [@container_(max-width:_700px)]:gap-2.5 flex flex-col items-stretch " +
  "justify-between gap-4 min-h-39 px-5 py-4.5 border border-solid border-divider rounded-surface bg-surface " +
  "text-inherit text-left [&:hover]:bg-surface-subtle [&:hover]:border-text-secondary " +
  "[@media_(max-width:_760px)]:min-h-0 [@media_(max-width:_760px)]:p-4.5 [@media_(max-width:_760px)]:rounded-[18px]";

const summaryTileTitleClass =
  "m-0 text-[1.1875rem] font-[660] tracking-[-0.035em] leading-[1.25] wrap-anywhere";

const summaryTileDescriptionClass =
  "mx-0 mt-1 mb-0 text-[0.875rem] text-text-secondary leading-[1.45] wrap-anywhere";

const miniSwatchClass =
  "relative block w-[min(28%,56px)] h-9.5 flex-none overflow-hidden rounded-lg border border-solid " +
  "border-[rgba(136,136,136,0.28)] before:absolute before:left-[14%] before:top-[24%] before:h-[12%] " +
  "before:w-[34%] before:rounded-[4px] after:absolute after:left-[14%] after:top-[50%] after:h-[10%] " +
  "after:w-[72%] after:rounded-[4px] after:bg-[#999999] after:[box-shadow:0_7px_#aaaaaa]";

// Both palettes stay visible so this preview depicts the theme choice itself.
const miniSwatchPreviews = {
  light: "bg-[#eeeeee] before:bg-[#171717]",
  dark: "bg-[#242424] before:bg-white",
  system: "[background:linear-gradient(112deg,#eeeeee_50%,#242424_50%)] before:bg-[#171717]",
};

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
    <div className="flex flex-col gap-5">
      <section className={settingsCardClass} aria-label="Profile">
        <div className="flex items-center gap-4 min-w-0">
          <span className="grid place-items-center flex-none rounded-[50%] bg-action text-on-action font-[680] tracking-[0]
                  size-15 text-[1.3125rem] [@media_(max-width:_760px)]:size-12
                  [@media_(max-width:_760px)]:text-[1.0625rem]" aria-hidden="true">
            {avatarInitials}
          </span>
          <div className="min-w-0 flex-1">
            <h3 className="m-0 text-[1.3125rem] font-[650] tracking-[-0.036em] leading-[1.22] wrap-anywhere">{profileName}</h3>
            <p className="mx-0 mt-[3px] mb-0 text-[0.875rem] text-text-secondary wrap-anywhere">
              @{user?.username} · {isAdmin ? "Administrator" : "Member"}
            </p>
          </div>
        </div>

        <form onSubmit={(e) => void handleProfileSubmit(e)} className="flex items-end gap-3 mt-5.5 [@media_(max-width:_760px)]:flex-wrap [@media_(max-width:_760px)]:mt-4.5" noValidate>
          <div className={`${fieldClass} flex-1 min-w-0 [@media_(max-width:_760px)]:flex-[1_0_100%]`}>
            <label htmlFor={`${formId}-display-name`} className={fieldLabelClass}>
              Display name
            </label>
            <input
              id={`${formId}-display-name`}
              type="text"
              className={inputClass({ minHeight: "min-h-11.5" })}
              value={displayName}
              onChange={(e) => setDisplayName(e.target.value)}
              maxLength={80}
              required
            />
          </div>

          <button
            type="submit"
            className={btnClass("primary", { compact: true, minHeight: "min-h-11.5", className: "flex-none" })}
            disabled={savingProfile}
          >
            <span>{savingProfile ? "Saving..." : "Save profile"}</span>
          </button>
        </form>

        {profileError && (
          <div className={inlineBannerClass("error", "mt-4")} role="alert">
            <AlertIcon size={18} />
            <span>{profileError}</span>
          </div>
        )}
        {profileSaved && (
          <div className={inlineBannerClass("info", "mt-4")} role="status">
            <CheckIcon size={18} />
            <span>{profileSaved}</span>
          </div>
        )}
      </section>

      <div className="flex flex-col gap-3">
        <h3 className="mx-0 mt-0.5 mb-0 text-[1.25rem] font-[650] tracking-[-0.036em] leading-[1.25] text-text-primary">Security</h3>
        <section className={settingsListCardClass} aria-label="Security">
          <div>
            <button
              type="button"
              className={`${settingsRowClass} group/settings-row cursor-pointer`}
              aria-expanded={passwordOpen}
              aria-controls={passwordPanelId}
              onClick={() => {
                setPasswordOpen((prev) => !prev);
                setPasswordError(null);
              }}
            >
              <span className={settingsSymbolClass} aria-hidden="true">
                <KeyIcon size={20} />
              </span>
              <span className="block flex-1 min-w-0 [@media_(max-width:_760px)]:min-w-35">
                <span className={`${settingsRowTitleClass} group-hover/settings-row:underline`}>Password</span>
                <span className={settingsRowDescriptionClass}>
                  {passwordOpen
                    ? "Changing your password signs you out on all other devices."
                    : passwordSaved || "Change your account password."}
                </span>
              </span>
              {passwordOpen ? (
                <span className="text-[0.875rem] font-[560] text-text-secondary">Close</span>
              ) : (
                <ChevronRightIcon size={20} className="text-text-secondary flex-none" />
              )}
            </button>

            {passwordOpen && (
              <div id={passwordPanelId} className="px-0 pt-1 pb-6 flex flex-col gap-4">
                {passwordError && (
                  <div className={inlineBannerClass("error")} role="alert">
                    <AlertIcon size={18} />
                    <span>{passwordError}</span>
                  </div>
                )}
                {passwordSaved && (
                  <div className={inlineBannerClass("info")} role="status">
                    <CheckIcon size={18} />
                    <span>{passwordSaved}</span>
                  </div>
                )}

                <form
                  onSubmit={(e) => void handlePasswordSubmit(e)}
                  className={formStackClass}
                  noValidate
                >
                  <div className={fieldClass}>
                    <label htmlFor={`${formId}-current-pw`} className={fieldLabelClass}>
                      Current password
                    </label>
                    <input
                      id={`${formId}-current-pw`}
                      type="password"
                      className={inputClass()}
                      value={currentPassword}
                      onChange={(e) => setCurrentPassword(e.target.value)}
                      autoComplete="current-password"
                      required
                    />
                  </div>

                  <div className="grid grid-cols-2 gap-3.5 [@media_(max-width:_760px)]:p-4.5">
                    <div className={fieldClass}>
                      <label htmlFor={`${formId}-new-pw`} className={fieldLabelClass}>
                        New password
                      </label>
                      <input
                        id={`${formId}-new-pw`}
                        type="password"
                        className={inputClass()}
                        value={newPassword}
                        onChange={(e) => setNewPassword(e.target.value)}
                        autoComplete="new-password"
                        placeholder="At least 8 characters"
                        minLength={8}
                        maxLength={128}
                        required
                      />
                    </div>

                    <div className={fieldClass}>
                      <label htmlFor={`${formId}-confirm-pw`} className={fieldLabelClass}>
                        Confirm new password
                      </label>
                      <input
                        id={`${formId}-confirm-pw`}
                        type="password"
                        className={inputClass()}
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
                      className={btnClass("primary", { compact: true })}
                      disabled={savingPassword}
                    >
                      <span>{savingPassword ? "Updating password..." : "Update password"}</span>
                    </button>
                  </div>
                </form>
              </div>
            )}
          </div>

          <div className="border-t [border-top-style:solid] border-divider">
            <button
              type="button"
              className={`${settingsRowClass} group/settings-row cursor-pointer`}
              onClick={() => onOpenSection?.("Devices")}
            >
              <span className={settingsSymbolClass} aria-hidden="true">
                <DevicesIcon size={20} />
              </span>
              <span className="block flex-1 min-w-0 [@media_(max-width:_760px)]:min-w-35">
                <span className={`${settingsRowTitleClass} group-hover/settings-row:underline`}>Devices</span>
                <span className={settingsRowDescriptionClass}>{devicesDescription}</span>
              </span>
              <ChevronRightIcon size={20} className="text-text-secondary flex-none" />
            </button>
          </div>
        </section>
      </div>

      <div className="flex flex-col gap-3 @container">
        <h3 className="mx-0 mt-0.5 mb-0 text-[1.25rem] font-[650] tracking-[-0.036em] leading-[1.25] text-text-primary">At a glance</h3>
        <div className="grid grid-cols-3 gap-4 [@container_(max-width:_700px)]:grid-cols-1">
          <button
            type="button"
            className={summaryTileClass}
            onClick={() => onOpenSection?.("Appearance")}
          >
            <div className="flex items-center justify-between gap-2.5 text-[1rem] font-[620] tracking-[-0.025em]">
              <span className="inline-flex items-center gap-[9px]">
                <ContrastIcon size={18} />
                Appearance
              </span>
              <ChevronRightIcon size={18} className="text-text-secondary flex-none" />
            </div>
            <div>
              <div className="flex items-center gap-1.5 mb-3.5" aria-hidden="true">
                {miniThemes.map((item) => (
                  <span
                    key={item}
                    className={`${miniSwatchClass} ${miniSwatchPreviews[item]} ${preference === item ? "outline-2 [outline-style:solid] outline-action outline-offset-2 mx-0.5" : ""}`}
                  />
                ))}
              </div>
              <h4 className={summaryTileTitleClass}>{formatThemeLabel(preference)} theme</h4>
              <p className={summaryTileDescriptionClass}>{reduceTransparency ? "Reduced transparency" : "Default transparency"}</p>
            </div>
          </button>

          <button
            type="button"
            className={summaryTileClass}
            onClick={() => onOpenSection?.("Maps & directions")}
          >
            <div className="flex items-center justify-between gap-2.5 text-[1rem] font-[620] tracking-[-0.025em]">
              <span className="inline-flex items-center gap-[9px]">
                <MapIcon size={18} />
                Maps &amp; directions
              </span>
              <ChevronRightIcon size={18} className="text-text-secondary flex-none" />
            </div>
            <div>
              <img className="[@container_(max-width:_700px)]:max-w-50 block w-full h-9.5 rounded-lg object-cover
                     object-[50%_80%] border border-solid border-divider mb-3.5" src={mapBackgrounds[mapAppearance.base]} alt="" />
              <h4 className={summaryTileTitleClass}>{mapAppearance.density} density</h4>
              <p className={summaryTileDescriptionClass}>
                {mapAppearance.base} map · {mapAppearance.icons} icons
              </p>
            </div>
          </button>

          <button
            type="button"
            className={summaryTileClass}
            onClick={() => onOpenSection?.("Instance")}
          >
            <div className="flex items-center justify-between gap-2.5 text-[1rem] font-[620] tracking-[-0.025em]">
              <span className="inline-flex items-center gap-[9px]">
                <ShieldIcon size={18} />
                Instance
              </span>
              <ChevronRightIcon size={18} className="text-text-secondary flex-none" />
            </div>
            <div>
              <span className="flex items-end h-11 flex-none text-text-primary mb-3" aria-hidden="true">
                <ServerIcon className="w-11.5 h-11.5 stroke-[1.35]" />
              </span>
              <h4 className={summaryTileTitleClass}>{serverName}</h4>
              <p className={summaryTileDescriptionClass}>{serverMeta}</p>
            </div>
          </button>
        </div>
      </div>
    </div>
  );
}
