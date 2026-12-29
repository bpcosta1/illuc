import { useEffect, useId, useState, type FormEvent } from "react";
import coastUrl from "@assets/photos/drawable-nodpi/travel_beach.webp";
import iconUrl from "@assets/icon.svg";
import { isApiError } from "../api/client";
import type { InvitationPreview } from "../api/types";
import { guessBrowserDeviceName, useAuth } from "../lib/auth";
import { formatRelativeTimestamp } from "../lib/dates";
import {
  AlertIcon,
  ArrowRightIcon,
  EyeIcon,
  EyeOffIcon,
  LogOutIcon,
  UsersIcon,
} from "../components/Icons";
import {
  btnClass,
  dialogActionsClass,
  fieldClass,
  fieldHintClass,
  fieldLabelClass,
  formStackClass,
  inlineBannerClass,
  inputClass,
  mutedCopyClass,
  mutedInlineClass,
  pageTitleClass,
} from "../components/uiClasses";
import {
  artworkScrimSigninClass,
  artworkTopbarClass,
  brandIconClass,
  brandPillClass,
  brandWordmarkClass,
  optionalDeviceFieldClass,
  passwordFieldClass,
  passwordToggleBtnClass,
  signinArtworkCaptionClass,
  signinArtworkImgClass,
  signinArtworkPaneClass,
  signinCardBrandClass,
  signinCardClass,
  signinCardIconClass,
  signinFormPaneClass,
  signinKickerClass,
  signinLayoutClass,
  signinTaglineClass,
} from "./authShellClasses";

interface InviteViewProps {
  token: string;
  onAccepted: (joinedTripId: string | null) => void;
  onGoToSignIn: () => void;
  onGoToTrips: () => void;
}

export function InviteView({
  token,
  onAccepted,
  onGoToSignIn,
  onGoToTrips,
}: InviteViewProps) {
  const { api, status, user, signOut, acceptInvitation } = useAuth();
  const formId = useId();

  const [preview, setPreview] = useState<InvitationPreview | null>(null);
  const [loading, setLoading] = useState(true);
  const [loadError, setLoadError] = useState<string | null>(null);

  const [username, setUsername] = useState("");
  const [displayName, setDisplayName] = useState("");
  const [password, setPassword] = useState("");
  const [confirmPassword, setConfirmPassword] = useState("");
  const [showPassword, setShowPassword] = useState(false);
  const [deviceName, setDeviceName] = useState(() => guessBrowserDeviceName());
  const [submitting, setSubmitting] = useState(false);
  const [submitError, setSubmitError] = useState<string | null>(null);

  useEffect(() => {
    let cancelled = false;
    api
      .previewInvitation(token)
      .then((result) => {
        if (!cancelled) {
          setPreview(result);
          setLoadError(null);
          setLoading(false);
        }
      })
      .catch((error: unknown) => {
        if (cancelled) return;
        if (isApiError(error)) {
          if (error.code === "invitation_used") {
            setLoadError("This invitation link has already been used.");
          } else if (error.code === "invitation_revoked") {
            setLoadError("This invitation link was revoked by an administrator.");
          } else if (error.code === "invitation_expired") {
            setLoadError("This invitation link has expired. Ask your administrator for a new one.");
          } else if (error.kind === "not_found") {
            setLoadError("This invitation link is not valid.");
          } else {
            setLoadError(error.message);
          }
        } else {
          setLoadError("Could not verify this invitation link. Check your connection.");
        }
        setLoading(false);
      });

    return () => {
      cancelled = true;
    };
  }, [api, token]);

  const handleAccept = async (event: FormEvent) => {
    event.preventDefault();
    setSubmitError(null);

    if (!username.trim()) {
      setSubmitError("Choose a username to continue.");
      return;
    }
    if (password.length < 8) {
      setSubmitError("Password must be at least 8 characters.");
      return;
    }
    if (password !== confirmPassword) {
      setSubmitError("Passwords do not match.");
      return;
    }

    setSubmitting(true);
    try {
      const response = await acceptInvitation(token, {
        username: username.trim(),
        displayName: displayName.trim() || null,
        password,
        deviceName: deviceName.trim() || null,
      });
      onAccepted(response.joinedTripId ?? null);
    } catch (error) {
      if (isApiError(error)) {
        if (error.code === "username_taken") {
          setSubmitError("That username is already taken. Choose a different username.");
        } else if (error.fields.length > 0) {
          setSubmitError(error.fields.map((item) => `${item.field}: ${item.message}`).join(" "));
        } else {
          setSubmitError(error.message);
        }
      } else {
        setSubmitError("Could not complete registration. Check your connection.");
      }
    } finally {
      setSubmitting(false);
    }
  };

  return (
    <div className={signinLayoutClass}>
      <div className={signinArtworkPaneClass}>
        <img
          src={coastUrl}
          alt="Sunlit coastal hills above a sandy beach"
          className={signinArtworkImgClass}
        />
        <div className={artworkScrimSigninClass} aria-hidden="true" />

        <div className={artworkTopbarClass}>
          <a
            className={brandPillClass}
            href="/"
            aria-label="Illuc home"
            onClick={(event) => {
              if (event.button === 0 && !event.ctrlKey && !event.metaKey && !event.shiftKey && !event.altKey) {
                event.preventDefault();
                if (status === "authenticated") onGoToTrips();
                else onGoToSignIn();
              }
            }}
          >
            <img src={iconUrl} alt="" className={brandIconClass} width={28} height={28} />
            <span className={brandWordmarkClass}>Illuc</span>
          </a>
        </div>

        <div className={signinArtworkCaptionClass}>
          <p className={signinKickerClass}>Invitation</p>
          <p className={signinTaglineClass}>
            Plan trips together while keeping your own private travel journal.
          </p>
        </div>
      </div>

      <main id="main-content" className={signinFormPaneClass}>
        <div className={signinCardClass}>
          <div className={signinCardBrandClass}>
            <img src={iconUrl} alt="" width={44} height={44} className={signinCardIconClass} />
            <div>
              <h1 className={pageTitleClass}>
                {preview?.trip ? `Join ${preview.trip.title}` : "Accept invitation"}
              </h1>
              <p className={mutedCopyClass}>
                {preview
                  ? `Invited by ${preview.invitedBy.displayName} (@${preview.invitedBy.username})`
                  : "Create your Illuc account"}
              </p>
            </div>
          </div>

          {loading ? (
            <p className={mutedCopyClass} role="status">
              Checking invitation link...
            </p>
          ) : loadError ? (
            <div className={formStackClass}>
              <div className={inlineBannerClass("error")} role="alert">
                <AlertIcon size={18} />
                <span>{loadError}</span>
              </div>
              <button type="button" className={btnClass("primary", { full: true })} onClick={onGoToSignIn}>
                <span>Go to sign in</span>
              </button>
            </div>
          ) : status === "authenticated" && user ? (
            <div className={formStackClass}>
              <div className={inlineBannerClass("info")} role="status">
                <UsersIcon size={18} />
                <span>
                  You are currently signed in as <strong>{user.displayName}</strong> (@{user.username}).
                  Registration invitations create a new account. Sign out first to accept this
                  invitation on this browser.
                </span>
              </div>
              <div className={dialogActionsClass}>
                <button type="button" className={btnClass("primary")} onClick={onGoToTrips}>
                  <span>Back to trips</span>
                </button>
                <button
                  type="button"
                  className={btnClass("secondary")}
                  onClick={() => void signOut()}
                >
                  <LogOutIcon size={16} />
                  <span>Sign out</span>
                </button>
              </div>
            </div>
          ) : preview ? (
            <form onSubmit={(e) => void handleAccept(e)} className={formStackClass} noValidate>
              <div className={inlineBannerClass("info")}>
                <UsersIcon size={18} />
                <span>
                  {preview.trip ? (
                    <>
                      You will join <strong>{preview.trip.title}</strong> as{" "}
                      <strong>{preview.tripRole === "editor" ? "Editor" : "Viewer"}</strong>.
                    </>
                  ) : (
                    "Create a personal account to plan private trips and collaborate with others."
                  )}{" "}
                  Expires {formatRelativeTimestamp(preview.expiresAt)}.
                </span>
              </div>

              {submitError && (
                <div className={inlineBannerClass("error")} role="alert">
                  <AlertIcon size={18} />
                  <span>{submitError}</span>
                </div>
              )}

              <div className={fieldClass}>
                <label htmlFor={`${formId}-username`} className={fieldLabelClass}>
                  Username
                </label>
                <input
                  id={`${formId}-username`}
                  type="text"
                  className={inputClass()}
                  value={username}
                  onChange={(e) => setUsername(e.target.value)}
                  autoComplete="username"
                  autoCapitalize="none"
                  spellCheck={false}
                  placeholder="e.g. joao"
                  maxLength={32}
                  required
                />
                <p className={fieldHintClass}>
                  2-32 characters: lowercase letters, digits, dots, underscores, or hyphens.
                </p>
              </div>

              <div className={fieldClass}>
                <label htmlFor={`${formId}-display`} className={fieldLabelClass}>
                  Display name <span className={mutedInlineClass}>(optional)</span>
                </label>
                <input
                  id={`${formId}-display`}
                  type="text"
                  className={inputClass()}
                  value={displayName}
                  onChange={(e) => setDisplayName(e.target.value)}
                  autoComplete="name"
                  placeholder="e.g. Joao Silva"
                  maxLength={80}
                />
              </div>

              <div className={fieldClass}>
                <label htmlFor={`${formId}-password`} className={fieldLabelClass}>
                  Password
                </label>
                <div className={passwordFieldClass}>
                  <input
                    id={`${formId}-password`}
                    type={showPassword ? "text" : "password"}
                    className={inputClass({ padding: "py-[7px] pl-[11px] pr-[52px]" })}
                    value={password}
                    onChange={(e) => setPassword(e.target.value)}
                    autoComplete="new-password"
                    placeholder="At least 8 characters"
                    minLength={8}
                    maxLength={128}
                    required
                  />
                  <button
                    type="button"
                    className={passwordToggleBtnClass}
                    onClick={() => setShowPassword((prev) => !prev)}
                    aria-label={showPassword ? "Hide password" : "Show password"}
                    aria-pressed={showPassword}
                  >
                    {showPassword ? <EyeOffIcon size={18} /> : <EyeIcon size={18} />}
                  </button>
                </div>
              </div>

              <div className={fieldClass}>
                <label htmlFor={`${formId}-confirm`} className={fieldLabelClass}>
                  Confirm password
                </label>
                <input
                  id={`${formId}-confirm`}
                  type={showPassword ? "text" : "password"}
                  className={inputClass()}
                  value={confirmPassword}
                  onChange={(e) => setConfirmPassword(e.target.value)}
                  autoComplete="new-password"
                  placeholder="Repeat password"
                  minLength={8}
                  maxLength={128}
                  required
                />
              </div>

              <details className={optionalDeviceFieldClass}>
                <summary>
                  Device label <span className={mutedInlineClass}>(optional)</span>
                </summary>
                <label htmlFor={`${formId}-device`} className={fieldLabelClass}>
                  Name this browser
                </label>
                <input
                  id={`${formId}-device`}
                  type="text"
                  className={inputClass()}
                  value={deviceName}
                  onChange={(e) => setDeviceName(e.target.value)}
                  maxLength={120}
                  placeholder="e.g. Laptop browser"
                />
              </details>

              <button type="submit" className={btnClass("primary", { full: true })} disabled={submitting}>
                <span>
                  {submitting
                    ? "Creating account..."
                    : preview.trip
                      ? "Create account and open trip"
                      : "Create account"}
                </span>
                <ArrowRightIcon size={17} />
              </button>

              <button
                type="button"
                className={btnClass("secondary", { full: true })}
                onClick={onGoToSignIn}
              >
                <span>Already have an account? Sign in</span>
              </button>
            </form>
          ) : null}
        </div>
      </main>
    </div>
  );
}
