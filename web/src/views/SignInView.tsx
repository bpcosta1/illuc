import { useId, useState, type FormEvent } from "react";
import coastUrl from "@assets/photos/drawable-nodpi/travel_beach.webp";
import iconUrl from "@assets/icon.svg";
import { isApiError } from "../api/client";
import { guessBrowserDeviceName, useAuth } from "../lib/auth";
import {
  AlertIcon,
  EyeIcon,
  EyeOffIcon,
  LockIcon,
  RefreshIcon,
  ShieldIcon,
  WifiOffIcon,
} from "../components/Icons";

export function SignInView({ noticeBanner }: { noticeBanner?: string } = {}) {
  const {
    signIn,
    completeSetup,
    needsSetup,
    serverInfo,
    connectionError,
    sessionNotice,
    clearNotice,
    retryCheck,
  } = useAuth();
  const formId = useId();

  const [setupToken, setSetupToken] = useState("");
  const [username, setUsername] = useState("");
  const [displayName, setDisplayName] = useState("");
  const [password, setPassword] = useState("");
  const [confirmPassword, setConfirmPassword] = useState("");
  const [showPassword, setShowPassword] = useState(false);
  const [deviceName, setDeviceName] = useState(() => guessBrowserDeviceName());
  const [submitting, setSubmitting] = useState(false);
  const [authError, setAuthError] = useState<string | null>(null);
  const [networkError, setNetworkError] = useState<string | null>(null);

  const handleLoginSubmit = async (event: FormEvent) => {
    event.preventDefault();
    setAuthError(null);
    setNetworkError(null);
    clearNotice();

    if (!username.trim()) {
      setAuthError("Enter your username to continue.");
      return;
    }
    if (!password) {
      setAuthError("Enter your password to continue.");
      return;
    }

    setSubmitting(true);
    try {
      await signIn(username, password, deviceName);
    } catch (error) {
      if (isApiError(error)) {
        if (error.code === "account_disabled") {
          setAuthError("This account has been disabled. Contact your instance administrator.");
        } else if (error.kind === "unauthorized") {
          setAuthError("Wrong username or password. Check your credentials and try again.");
        } else if (error.kind === "network" || error.kind === "server") {
          setNetworkError(error.message);
        } else {
          setAuthError(error.message);
        }
      } else {
        setNetworkError("Cannot reach the Illuc server. Check your connection and try again.");
      }
    } finally {
      setSubmitting(false);
    }
  };

  const handleSetupSubmit = async (event: FormEvent) => {
    event.preventDefault();
    setAuthError(null);
    setNetworkError(null);
    clearNotice();

    if (!setupToken.trim()) {
      setAuthError("Enter the one-time setup token from your server.");
      return;
    }
    if (!username.trim()) {
      setAuthError("Choose an administrator username.");
      return;
    }
    if (password.length < 8) {
      setAuthError("Password must be at least 8 characters.");
      return;
    }
    if (password !== confirmPassword) {
      setAuthError("Passwords do not match.");
      return;
    }

    setSubmitting(true);
    try {
      await completeSetup({
        setupToken: setupToken.trim(),
        username: username.trim(),
        displayName: displayName.trim() || null,
        password,
        deviceName: deviceName.trim() || null,
      });
    } catch (error) {
      if (isApiError(error)) {
        if (error.code === "setup_already_completed") {
          setAuthError("Initial setup has already been completed. Sign in with your account.");
          void retryCheck();
        } else if (error.code === "invalid_setup_token") {
          setAuthError("Invalid setup token. Check the token on your server and try again.");
        } else if (error.fields.length > 0) {
          setAuthError(error.fields.map((item) => `${item.field}: ${item.message}`).join(" "));
        } else if (error.kind === "network" || error.kind === "server") {
          setNetworkError(error.message);
        } else {
          setAuthError(error.message);
        }
      } else {
        setNetworkError("Cannot reach the Illuc server. Check your connection and try again.");
      }
    } finally {
      setSubmitting(false);
    }
  };

  const activeConnectionError = networkError ?? connectionError;

  return (
    <div className="signin-layout">
      <div className="signin-artwork-pane">
        <img
          src={coastUrl}
          alt="Sunlit coastal hills above a sandy beach"
          className="signin-artwork-img"
        />
        <div className="artwork-scrim artwork-scrim--signin" aria-hidden="true" />

        <div className="artwork-topbar">
          <a className="glass-control brand-pill no-underline text-inherit" href="/">
            <img src={iconUrl} alt="" className="brand-icon" width={28} height={28} />
            <span className="brand-wordmark">Illuc</span>
          </a>
        </div>

        <div className="signin-artwork-caption">
          <p className="signin-kicker">Self-hosted travel journal</p>
          <p className="signin-tagline">
            Keep your itinerary, flights and bookings together.
          </p>
        </div>
      </div>

      <main id="main-content" className="signin-form-pane">
        <div className="signin-card">
          <div className="signin-card-brand">
            <img src={iconUrl} alt="" width={44} height={44} className="signin-card-icon" />
            <div>
              <h1 className="page-title">
                {needsSetup ? "Set up Illuc" : "Sign in to Illuc"}
              </h1>
              <p className="muted-copy">
                {needsSetup
                  ? "Create the first administrator account for this instance"
                  : serverInfo
                    ? `Connected to ${serverInfo.name} v${serverInfo.version}`
                    : "Sign in with your account"}
              </p>
            </div>
          </div>

          {(noticeBanner || sessionNotice) && !needsSetup && (
            <div className="inline-banner inline-banner--info" role="status">
              <LockIcon size={18} />
              <span>{noticeBanner || sessionNotice}</span>
            </div>
          )}

          {activeConnectionError && (
            <div className="inline-banner inline-banner--connection" role="alert">
              <WifiOffIcon size={18} />
              <div className="banner-body">
                <strong>Server unreachable</strong>
                <span>{activeConnectionError}</span>
              </div>
              <button
                type="button"
                className="btn btn-secondary btn-compact"
                onClick={() => {
                  setNetworkError(null);
                  void retryCheck();
                }}
              >
                <RefreshIcon size={15} />
                <span>Retry</span>
              </button>
            </div>
          )}

          {authError && (
            <div className="inline-banner inline-banner--error" role="alert">
              <AlertIcon size={18} />
              <span>{authError}</span>
            </div>
          )}

          {needsSetup ? (
            <form onSubmit={(e) => void handleSetupSubmit(e)} className="form-stack" noValidate>
              <div className="field">
                <label htmlFor={`${formId}-setup-token`} className="field-label">
                  Setup token
                </label>
                <input
                  id={`${formId}-setup-token`}
                  type="text"
                  className="input"
                  value={setupToken}
                  onChange={(e) => setSetupToken(e.target.value)}
                  autoComplete="off"
                  spellCheck={false}
                  placeholder="Paste one-time setup token"
                  required
                />
                <p className="field-hint">
                  Retrieve with{" "}
                  <code>docker compose exec app cat /run/illuc-secrets/setup_token</code>.
                </p>
              </div>

              <div className="field">
                <label htmlFor={`${formId}-setup-username`} className="field-label">
                  Administrator username
                </label>
                <input
                  id={`${formId}-setup-username`}
                  type="text"
                  className="input"
                  value={username}
                  onChange={(e) => setUsername(e.target.value)}
                  autoComplete="username"
                  autoCapitalize="none"
                  spellCheck={false}
                  placeholder="e.g. alex"
                  maxLength={32}
                  required
                />
                <p className="field-hint">
                  2-32 characters: lowercase letters, digits, dots, underscores, or hyphens.
                </p>
              </div>

              <div className="field">
                <label htmlFor={`${formId}-setup-display`} className="field-label">
                  Display name <span className="muted-inline">(optional)</span>
                </label>
                <input
                  id={`${formId}-setup-display`}
                  type="text"
                  className="input"
                  value={displayName}
                  onChange={(e) => setDisplayName(e.target.value)}
                  autoComplete="name"
                  placeholder="e.g. Alex Costa"
                  maxLength={80}
                />
              </div>

              <div className="field">
                <label htmlFor={`${formId}-setup-password`} className="field-label">
                  Password
                </label>
                <div className="password-field">
                  <input
                    id={`${formId}-setup-password`}
                    type={showPassword ? "text" : "password"}
                    className="input password-field-input"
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
                    className="password-toggle-btn"
                    onClick={() => setShowPassword((prev) => !prev)}
                    aria-label={showPassword ? "Hide password" : "Show password"}
                    aria-pressed={showPassword}
                  >
                    {showPassword ? <EyeOffIcon size={18} /> : <EyeIcon size={18} />}
                  </button>
                </div>
              </div>

              <div className="field">
                <label htmlFor={`${formId}-setup-confirm`} className="field-label">
                  Confirm password
                </label>
                <input
                  id={`${formId}-setup-confirm`}
                  type={showPassword ? "text" : "password"}
                  className="input"
                  value={confirmPassword}
                  onChange={(e) => setConfirmPassword(e.target.value)}
                  autoComplete="new-password"
                  placeholder="Repeat password"
                  minLength={8}
                  maxLength={128}
                  required
                />
              </div>

              <details className="optional-device-field">
                <summary>
                  Device label <span className="muted-inline">(optional)</span>
                </summary>
                <label htmlFor={`${formId}-device`} className="field-label">
                  Name this browser
                </label>
                <input
                  id={`${formId}-device`}
                  type="text"
                  className="input"
                  value={deviceName}
                  onChange={(e) => setDeviceName(e.target.value)}
                  maxLength={120}
                  placeholder="e.g. Laptop browser"
                />
                <p className="field-hint">
                  Helps you recognize this browser later in Devices &amp; sessions.
                </p>
              </details>

              <button
                type="submit"
                className="btn btn-primary btn-full"
                disabled={submitting}
              >
                <ShieldIcon size={18} />
                <span>{submitting ? "Creating account..." : "Create administrator account"}</span>
              </button>
            </form>
          ) : (
            <form onSubmit={(e) => void handleLoginSubmit(e)} className="form-stack" noValidate>
              <div className="field">
                <label htmlFor={`${formId}-username`} className="field-label">
                  Username
                </label>
                <input
                  id={`${formId}-username`}
                  type="text"
                  className="input"
                  value={username}
                  onChange={(e) => setUsername(e.target.value)}
                  autoComplete="username"
                  autoCapitalize="none"
                  spellCheck={false}
                  placeholder="Enter your username"
                  required
                  aria-invalid={Boolean(authError)}
                />
              </div>

              <div className="field">
                <label htmlFor={`${formId}-password`} className="field-label">
                  Password
                </label>
                <div className="password-field">
                  <input
                    id={`${formId}-password`}
                    type={showPassword ? "text" : "password"}
                    className="input password-field-input"
                    value={password}
                    onChange={(e) => setPassword(e.target.value)}
                    autoComplete="current-password"
                    placeholder="Enter your password"
                    required
                    aria-invalid={Boolean(authError)}
                  />
                  <button
                    type="button"
                    className="password-toggle-btn"
                    onClick={() => setShowPassword((prev) => !prev)}
                    aria-label={showPassword ? "Hide password" : "Show password"}
                    aria-pressed={showPassword}
                  >
                    {showPassword ? <EyeOffIcon size={18} /> : <EyeIcon size={18} />}
                  </button>
                </div>
              </div>

              <details className="optional-device-field">
                <summary>
                  Device label <span className="muted-inline">(optional)</span>
                </summary>
                <label htmlFor={`${formId}-device`} className="field-label">
                  Name this browser
                </label>
                <input
                  id={`${formId}-device`}
                  type="text"
                  className="input"
                  value={deviceName}
                  onChange={(e) => setDeviceName(e.target.value)}
                  maxLength={120}
                  placeholder="e.g. Laptop browser"
                />
                <p className="field-hint">
                  Helps you recognize this browser later in Devices &amp; sessions.
                </p>
              </details>

              <button
                type="submit"
                className="btn btn-primary btn-full"
                disabled={submitting}
              >
                <LockIcon size={18} />
                <span>{submitting ? "Signing in..." : "Sign in"}</span>
              </button>

              <p className="field-hint">
                Accounts are invite-only. Ask your instance administrator for an invitation link.
              </p>
            </form>
          )}
        </div>
      </main>
    </div>
  );
}
