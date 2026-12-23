import { useId, useState, type FormEvent } from "react";
import coastUrl from "@assets/coast.svg";
import iconUrl from "@assets/icon.svg";
import { isApiError } from "../api/client";
import { guessBrowserDeviceName, useAuth } from "../lib/auth";
import { AlertIcon, EyeIcon, EyeOffIcon, LockIcon, RefreshIcon, WifiOffIcon } from "../components/Icons";
import { ThemeButton } from "../components/ThemeButton";

export function SignInView() {
  const { signIn, serverInfo, connectionError, sessionNotice, clearNotice, retryCheck } = useAuth();
  const formId = useId();

  const [password, setPassword] = useState("");
  const [showPassword, setShowPassword] = useState(false);
  const [deviceName, setDeviceName] = useState(() => guessBrowserDeviceName());
  const [submitting, setSubmitting] = useState(false);
  const [authError, setAuthError] = useState<string | null>(null);
  const [networkError, setNetworkError] = useState<string | null>(null);

  const handleSubmit = async (event: FormEvent) => {
    event.preventDefault();
    setAuthError(null);
    setNetworkError(null);
    clearNotice();

    if (!password) {
      setAuthError("Enter the instance password to continue.");
      return;
    }

    setSubmitting(true);
    try {
      await signIn(password, deviceName);
    } catch (error) {
      if (isApiError(error)) {
        if (error.kind === "unauthorized") {
          setAuthError("Wrong instance password. Check the password and try again.");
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
          alt="Sunlit coastal hills, hillside homes, and deep teal sea"
          className="signin-artwork-img"
        />
        <div className="artwork-scrim artwork-scrim--signin" aria-hidden="true" />

        <div className="artwork-topbar">
          <div className="glass-control brand-pill">
            <img src={iconUrl} alt="" className="brand-icon" width={28} height={28} />
            <span className="brand-wordmark">Illuc</span>
          </div>
          <ThemeButton surface="glass" showLabel />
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
              <h1 className="page-title">Sign in to Illuc</h1>
              <p className="muted-copy">
                {serverInfo
                  ? `Connected to ${serverInfo.name} v${serverInfo.version}`
                  : "Enter your household instance password"}
              </p>
            </div>
          </div>

          {sessionNotice && (
            <div className="inline-banner inline-banner--info" role="status">
              <LockIcon size={18} />
              <span>{sessionNotice}</span>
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

          <form onSubmit={(e) => void handleSubmit(e)} className="form-stack" noValidate>
            <div className="field">
              <label htmlFor={`${formId}-password`} className="field-label">
                Instance password
              </label>
              <div className="password-field">
                <input
                  id={`${formId}-password`}
                  type={showPassword ? "text" : "password"}
                  className="input password-field-input"
                  value={password}
                  onChange={(e) => setPassword(e.target.value)}
                  autoComplete="current-password"
                  placeholder="Enter instance password"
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

            <div className="field">
              <label htmlFor={`${formId}-device`} className="field-label">
                Device label <span className="muted-inline">(optional)</span>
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
            </div>

            <button
              type="submit"
              className="btn btn-primary btn-full"
              disabled={submitting}
            >
              <LockIcon size={18} />
              <span>{submitting ? "Signing in..." : "Sign in"}</span>
            </button>
          </form>
        </div>
      </main>
    </div>
  );
}
