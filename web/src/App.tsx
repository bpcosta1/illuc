import { useEffect } from "react";
import iconUrl from "@assets/icon.svg";
import { TimeZoneDatalist } from "./components/TimeZoneDatalist";
import { AuthProvider, useAuth } from "./lib/auth";
import { useAppRoute } from "./lib/router";
import { ThemeProvider } from "./lib/theme";
import { SignInView } from "./views/SignInView";
import { TripDetailView } from "./views/TripDetailView";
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

  if (status === "unauthenticated") {
    return <SignInView />;
  }

  if (route.name === "trip") {
    return (
      <TripDetailView
        key={route.tripId}
        tripId={route.tripId}
        onBack={() => navigate({ name: "trips" })}
      />
    );
  }

  return (
    <TripsView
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
        <TimeZoneDatalist />
      </AuthProvider>
    </ThemeProvider>
  );
}
