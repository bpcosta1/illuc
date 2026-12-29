import { useEffect, useState } from "react";
import coastUrl from "@assets/photos/drawable-nodpi/travel_beach.webp";
import iconUrl from "@assets/icon.svg";
import { isApiError } from "../api/client";
import type { TripInvitationPreview } from "../api/types";
import { useAuth } from "../lib/auth";
import { formatDateRange, formatRelativeTimestamp } from "../lib/dates";
import { AlertIcon, ArrowRightIcon, CalendarIcon, UsersIcon } from "../components/Icons";
import {
  btnClass,
  formStackClass,
  inlineBannerClass,
  mutedCopyClass,
  pageTitleClass,
} from "../components/uiClasses";
import {
  artworkScrimSigninClass,
  artworkTopbarClass,
  brandIconClass,
  brandPillClass,
  brandWordmarkClass,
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

interface TripJoinViewProps {
  token: string;
  onJoined: (tripId: string) => void;
  onGoToTrips: () => void;
}

export function TripJoinView({ token, onJoined, onGoToTrips }: TripJoinViewProps) {
  const { api, user } = useAuth();
  const [preview, setPreview] = useState<TripInvitationPreview | null>(null);
  const [loading, setLoading] = useState(true);
  const [loadError, setLoadError] = useState<string | null>(null);
  const [joining, setJoining] = useState(false);
  const [joinError, setJoinError] = useState<string | null>(null);

  useEffect(() => {
    let cancelled = false;
    api
      .previewTripInvitation(token)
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
          if (error.code === "trip_invitation_revoked") {
            setLoadError("This trip invite link has been revoked by the trip owner.");
          } else if (error.code === "trip_invitation_expired") {
            setLoadError("This trip invite link has expired. Ask the trip owner for a new link.");
          } else if (error.kind === "not_found") {
            setLoadError("This trip invite link is not valid.");
          } else {
            setLoadError(error.message);
          }
        } else {
          setLoadError("Could not verify this trip invite link. Check your connection.");
        }
        setLoading(false);
      });

    return () => {
      cancelled = true;
    };
  }, [api, token]);

  const handleJoin = async () => {
    setJoinError(null);
    setJoining(true);
    try {
      const response = await api.acceptTripInvitation(token);
      onJoined(response.tripId);
    } catch (error) {
      if (isApiError(error)) {
        setJoinError(error.message);
      } else {
        setJoinError("Could not join this trip. Check your connection.");
      }
    } finally {
      setJoining(false);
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
                onGoToTrips();
              }
            }}
          >
            <img src={iconUrl} alt="" className={brandIconClass} width={28} height={28} />
            <span className={brandWordmarkClass}>Illuc</span>
          </a>
        </div>

        <div className={signinArtworkCaptionClass}>
          <p className={signinKickerClass}>Trip invitation</p>
          <p className={signinTaglineClass}>
            Join an existing trip to share itineraries, saved places, and assigned tickets.
          </p>
        </div>
      </div>

      <main id="main-content" className={signinFormPaneClass}>
        <div className={signinCardClass}>
          <div className={signinCardBrandClass}>
            <img src={iconUrl} alt="" width={44} height={44} className={signinCardIconClass} />
            <div>
              <h1 className={pageTitleClass}>
                {preview ? `Join ${preview.tripTitle}` : "Trip invitation"}
              </h1>
              <p className={mutedCopyClass}>
                {preview
                  ? `Shared by ${preview.invitedBy.displayName} (@${preview.invitedBy.username})`
                  : "Checking trip link"}
              </p>
            </div>
          </div>

          {loading ? (
            <p className={mutedCopyClass} role="status">
              Checking trip invite link...
            </p>
          ) : loadError ? (
            <div className={formStackClass}>
              <div className={inlineBannerClass("error")} role="alert">
                <AlertIcon size={18} />
                <span>{loadError}</span>
              </div>
              <button type="button" className={btnClass("primary", { full: true })} onClick={onGoToTrips}>
                <span>Back to trips</span>
              </button>
            </div>
          ) : preview ? (
            <div className={formStackClass}>
              <div className={inlineBannerClass("info")}>
                <UsersIcon size={18} />
                <span>
                  {preview.alreadyMember ? (
                    <>
                      You are already on <strong>{preview.tripTitle}</strong> as{" "}
                      <strong>
                        {preview.currentRole === "owner"
                          ? "Owner"
                          : preview.currentRole === "editor"
                            ? "Editor"
                            : "Viewer"}
                      </strong>
                      .
                    </>
                  ) : (
                    <>
                      Joining as <strong>{user?.displayName || user?.username}</strong> with{" "}
                      <strong>{preview.role === "editor" ? "Editor" : "Viewer"}</strong> access.
                    </>
                  )}{" "}
                  Link expires {formatRelativeTimestamp(preview.expiresAt)}.
                </span>
              </div>

              {(preview.startDate || preview.endDate) && (
                <p className={mutedCopyClass} style={{ display: "flex", alignItems: "center", gap: 6 }}>
                  <CalendarIcon size={15} />
                  <span>{formatDateRange(preview.startDate, preview.endDate)}</span>
                </p>
              )}

              {joinError && (
                <div className={inlineBannerClass("error")} role="alert">
                  <AlertIcon size={18} />
                  <span>{joinError}</span>
                </div>
              )}

              {preview.alreadyMember ? (
                <button
                  type="button"
                  className={btnClass("primary", { full: true })}
                  onClick={() => onJoined(preview.tripId)}
                >
                  <span>Open trip</span>
                  <ArrowRightIcon size={17} />
                </button>
              ) : (
                <button
                  type="button"
                  className={btnClass("primary", { full: true })}
                  disabled={joining}
                  onClick={() => void handleJoin()}
                >
                  <span>{joining ? "Joining trip..." : `Join ${preview.tripTitle}`}</span>
                  <ArrowRightIcon size={17} />
                </button>
              )}

              <button type="button" className={btnClass("secondary", { full: true })} onClick={onGoToTrips}>
                <span>Back to trips</span>
              </button>
            </div>
          ) : null}
        </div>
      </main>
    </div>
  );
}
