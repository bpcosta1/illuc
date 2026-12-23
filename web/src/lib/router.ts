import { useCallback, useEffect, useState } from "react";

export type AppRoute =
  | { name: "trips" }
  | { name: "trip"; tripId: string }
  | { name: "login" };

export function parseRoute(pathname: string): AppRoute {
  const clean = pathname.replace(/\/+$/, "") || "/";
  if (clean === "/login") {
    return { name: "login" };
  }
  const tripMatch = /^\/trips\/([^/]+)$/.exec(clean);
  if (tripMatch && tripMatch[1]) {
    try {
      return { name: "trip", tripId: decodeURIComponent(tripMatch[1]) };
    } catch {
      return { name: "trip", tripId: tripMatch[1] };
    }
  }
  return { name: "trips" };
}

export function routeToPath(route: AppRoute): string {
  switch (route.name) {
    case "trips":
      return "/";
    case "login":
      return "/login";
    case "trip":
      return `/trips/${encodeURIComponent(route.tripId)}`;
  }
}

export function useAppRoute() {
  const [route, setRoute] = useState<AppRoute>(() => parseRoute(window.location.pathname));

  useEffect(() => {
    const onPopState = () => {
      setRoute(parseRoute(window.location.pathname));
    };
    window.addEventListener("popstate", onPopState);
    return () => window.removeEventListener("popstate", onPopState);
  }, []);

  const navigate = useCallback((next: AppRoute, options?: { replace?: boolean }) => {
    const targetPath = routeToPath(next);
    if (window.location.pathname !== targetPath) {
      if (options?.replace) {
        window.history.replaceState({}, "", targetPath);
      } else {
        window.history.pushState({}, "", targetPath);
      }
    }
    setRoute(next);
  }, []);

  return { route, navigate };
}
