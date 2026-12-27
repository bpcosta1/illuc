import { useCallback, useEffect, useState } from "react";

export type AppRoute =
  | { name: "settings" }
  | { name: "trips" }
  | { name: "trip"; tripId: string }
  | { name: "login" }
  | { name: "invite"; token: string }
  | { name: "join"; token: string };

export function parseRoute(pathname: string): AppRoute {
  const clean = pathname.replace(/\/+$/, "") || "/";
  if (clean === "/settings") return { name: "settings" };
  if (clean === "/login") {
    return { name: "login" };
  }
  const inviteMatch = /^\/invite\/([^/]+)$/.exec(clean);
  if (inviteMatch && inviteMatch[1]) {
    try {
      return { name: "invite", token: decodeURIComponent(inviteMatch[1]) };
    } catch {
      return { name: "invite", token: inviteMatch[1] };
    }
  }
  const joinMatch = /^\/join\/([^/]+)$/.exec(clean);
  if (joinMatch && joinMatch[1]) {
    try {
      return { name: "join", token: decodeURIComponent(joinMatch[1]) };
    } catch {
      return { name: "join", token: joinMatch[1] };
    }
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
    case "settings": return "/settings";
    case "trips":
      return "/";
    case "login":
      return "/login";
    case "invite":
      return `/invite/${encodeURIComponent(route.token)}`;
    case "join":
      return `/join/${encodeURIComponent(route.token)}`;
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
