import { useEffect } from "react";
import iconUrl from "@assets/icon.svg";
import { AuthProvider, useAuth } from "./lib/auth";
import { useAppRoute } from "./lib/router";
import { ThemeProvider } from "./lib/theme";
import { InviteView } from "./views/InviteView";
import { SignInView } from "./views/SignInView";
import { TripDetailView } from "./views/TripDetailView";
import { TripJoinView } from "./views/TripJoinView";
import { SettingsView } from "./views/SettingsView";
import { TripsView } from "./views/TripsView";

function AppContent() {
  const { status } = useAuth();
  const { route, navigate } = useAppRoute();

  // Keep /login synchronized with authenticated state without losing deep links like /trips/:id.
  useEffect(() => {
    if (status === "authenticated" && route.name === "login") {
      navigate({ name: "trips" }, { replace: true });
    }
  }, [navigate, route.name, status]);

  if (status === "checking") {
    return (
      <div className="splash-screen" role="status" aria-live="polite">
        <img src={iconUrl} alt="" width={56} height={56} className="splash-icon" />
        <p className="splash-brand">Illuc</p>
        <p className="muted-copy">Connecting to your travel journal...</p>
      </div>
    );
  }

  if (route.name === "invite") {
    return (
      <InviteView
        key={route.token}
        token={route.token}
        onAccepted={(joinedTripId) =>
          navigate(
            joinedTripId ? { name: "trip", tripId: joinedTripId } : { name: "trips" },
            { replace: true },
          )
        }
        onGoToSignIn={() => navigate({ name: "login" }, { replace: true })}
        onGoToTrips={() => navigate({ name: "trips" }, { replace: true })}
      />
    );
  }

  if (status === "unauthenticated") {
    return (
      <SignInView
        noticeBanner={
          route.name === "join"
            ? "Sign in with your existing Illuc account to join this trip. New accounts can only be invited from global Settings."
            : undefined
        }
      />
    );
  }

  if (route.name === "join") {
    return (
      <TripJoinView
        key={route.token}
        token={route.token}
        onJoined={(tripId) => navigate({ name: "trip", tripId }, { replace: true })}
        onGoToTrips={() => navigate({ name: "trips" }, { replace: true })}
      />
    );
  }

  if (route.name === "settings") return <SettingsView onHome={() => navigate({ name: "trips" })} />;
  const openSettings = () => navigate({ name: "settings" });

  if (route.name === "trip") {
    return (
      <TripDetailView
        onSettings={openSettings}
        key={route.tripId}
        tripId={route.tripId}
        onBack={() => navigate({ name: "trips" })}
      />
    );
  }

  return (
    <TripsView
      onSettings={openSettings}
      onOpenTrip={(tripId) => navigate({ name: "trip", tripId })}
    />
  );
}

export function App() {
  return (
    <ThemeProvider>
      <AuthProvider>
        <a href="#main-content" className="skip-link">
          Skip to content
        </a>
        <AppContent />
      </AuthProvider>
    </ThemeProvider>
  );
}
