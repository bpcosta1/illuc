import {
  readDirectionsProvider,
  writeDirectionsProvider,
  type DirectionsProvider,
} from "./directions";
import { mapStorageKey, readMapAppearance, type MapAppearance } from "./mapAppearance";
import {
  readTemperatureUnitPreference,
  resolveTemperatureUnit,
  writeTemperatureUnitPreference,
  type ResolvedTemperatureUnit,
  type TemperatureUnitPreference,
} from "./weather";
import { createContext, useContext, useEffect, useState, type ReactNode } from "react";

export type ThemePreference = "system" | "light" | "dark";
export type ResolvedTheme = "light" | "dark";

const TRANSPARENCY_KEY = "illuc.reduceTransparency";
const STORAGE_KEY = "illuc.theme";

function readStoredPreference(): ThemePreference {
  try {
    const raw = window.localStorage.getItem(STORAGE_KEY);
    if (raw === "light" || raw === "dark" || raw === "system") {
      return raw;
    }
  } catch {
    // Ignore storage read errors in restricted environments.
  }
  return "system";
}

function getSystemTheme(): ResolvedTheme {
  if (typeof window === "undefined" || typeof window.matchMedia !== "function") {
    return "light";
  }
  return window.matchMedia("(prefers-color-scheme: dark)").matches ? "dark" : "light";
}

interface ThemeContextValue {
  reduceTransparency: boolean;
  setReduceTransparency: (value: boolean) => void;
  mapAppearance: MapAppearance;
  setMapAppearance: (value: MapAppearance) => void;
  directionsProvider: DirectionsProvider;
  setDirectionsProvider: (value: DirectionsProvider) => void;
  temperatureUnit: TemperatureUnitPreference;
  resolvedTemperatureUnit: ResolvedTemperatureUnit;
  setTemperatureUnit: (value: TemperatureUnitPreference) => void;
  preference: ThemePreference;
  resolved: ResolvedTheme;
  setPreference: (pref: ThemePreference) => void;
}

const ThemeContext = createContext<ThemeContextValue | null>(null);

export function ThemeProvider({ children }: { children: ReactNode }) {
  const [reduceTransparency, setReduced] = useState(() => {
    try {
      return localStorage.getItem(TRANSPARENCY_KEY) === "true";
    } catch {
      return false;
    }
  });
  function setReduceTransparency(next: boolean) {
    setReduced(next);
    try {
      localStorage.setItem(TRANSPARENCY_KEY, String(next));
    } catch {
      // The preference still applies for this session.
    }
  }

  useEffect(() => {
    document.documentElement.dataset.reduceTransparency = String(reduceTransparency);
  }, [reduceTransparency]);

  const [mapAppearance, setMapState] = useState(readMapAppearance);
  const [directionsProvider, setDirectionsState] = useState<DirectionsProvider>(readDirectionsProvider);
  const [temperatureUnit, setTemperatureUnitState] = useState<TemperatureUnitPreference>(
    readTemperatureUnitPreference,
  );
  const resolvedTemperatureUnit = resolveTemperatureUnit(temperatureUnit);
  function setMapAppearance(next: MapAppearance) {
    setMapState(next);
    try {
      localStorage.setItem(mapStorageKey, JSON.stringify(next));
    } catch {
      // Keep using the in-memory preference if browser storage is restricted.
    }
  }
  function setDirectionsProvider(next: DirectionsProvider) {
    setDirectionsState(next);
    writeDirectionsProvider(next);
  }
  function setTemperatureUnit(next: TemperatureUnitPreference) {
    setTemperatureUnitState(next);
    writeTemperatureUnitPreference(next);
  }

  const [preference, setPreferenceState] = useState<ThemePreference>(() => readStoredPreference());
  const [systemTheme, setSystemTheme] = useState<ResolvedTheme>(() => getSystemTheme());

  const resolved: ResolvedTheme = preference === "system" ? systemTheme : preference;

  useEffect(() => {
    if (typeof window === "undefined" || typeof window.matchMedia !== "function") {
      return;
    }
    const media = window.matchMedia("(prefers-color-scheme: dark)");
    const listener = (event: MediaQueryListEvent) => {
      setSystemTheme(event.matches ? "dark" : "light");
    };
    media.addEventListener("change", listener);
    return () => media.removeEventListener("change", listener);
  }, []);

  useEffect(() => {
    document.documentElement.dataset.resolvedTheme = resolved;
    document.documentElement.dataset.themePreference = preference;
    const themeMeta = document.querySelector('meta[name="theme-color"]');
    if (themeMeta) {
      themeMeta.setAttribute("content", resolved === "dark" ? "#101010" : "#FFFFFF");
    }
  }, [preference, resolved]);

  const setPreference = (next: ThemePreference) => {
    setPreferenceState(next);
    try {
      window.localStorage.setItem(STORAGE_KEY, next);
    } catch {
      // Ignore storage write errors.
    }
  };

  return (
    <ThemeContext.Provider
      value={{
        reduceTransparency,
        setReduceTransparency,
        mapAppearance,
        setMapAppearance,
        directionsProvider,
        setDirectionsProvider,
        temperatureUnit,
        resolvedTemperatureUnit,
        setTemperatureUnit,
        preference,
        resolved,
        setPreference,
      }}
    >
      {children}
    </ThemeContext.Provider>
  );
}

export function useTheme(): ThemeContextValue {
  const value = useContext(ThemeContext);
  if (!value) {
    throw new Error("useTheme must be used within ThemeProvider");
  }
  return value;
}

// eslint-disable-next-line react-refresh/only-export-components
export function useDirectionsProvider(): DirectionsProvider {
  const value = useContext(ThemeContext);
  return value?.directionsProvider ?? readDirectionsProvider();
}
