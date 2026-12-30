import type { SVGProps } from "react";
import type { BookingCategory, StopCategory, TransportMode } from "../api/types";
import { symbols, type SymbolName } from "../lib/poiIcons";
import type { WeatherIconName } from "../lib/weather";

type IconProps = SVGProps<SVGSVGElement> & {
  size?: number;
};

function BaseIcon({ size = 20, children, ...props }: IconProps) {
  return (
    <svg
      width={size}
      height={size}
      viewBox="0 0 24 24"
      fill="none"
      stroke="currentColor"
      strokeWidth={1.85}
      strokeLinecap="round"
      strokeLinejoin="round"
      aria-hidden="true"
      {...props}
    >
      {children}
    </svg>
  );
}

export function PlusIcon(props: IconProps) {
  return (
    <BaseIcon {...props}>
      <path d="M12 5v14M5 12h14" />
    </BaseIcon>
  );
}

export function ArrowLeftIcon(props: IconProps) {
  return (
    <BaseIcon {...props}>
      <path d="M19 12H5M11 6l-6 6 6 6" />
    </BaseIcon>
  );
}

export function ArrowRightIcon(props: IconProps) {
  return (
    <BaseIcon {...props}>
      <path d="M5 12h14M13 6l6 6-6 6" />
    </BaseIcon>
  );
}

export function ChevronUpIcon(props: IconProps) {
  return (
    <BaseIcon {...props}>
      <path d="m6 14 6-6 6 6" />
    </BaseIcon>
  );
}

export function ChevronDownIcon(props: IconProps) {
  return (
    <BaseIcon {...props}>
      <path d="m6 10 6 6 6-6" />
    </BaseIcon>
  );
}

export function ChevronLeftIcon(props: IconProps) {
  return (
    <BaseIcon {...props}>
      <path d="m14 6-6 6 6 6" />
    </BaseIcon>
  );
}

export function ChevronRightIcon(props: IconProps) {
  return (
    <BaseIcon {...props}>
      <path d="m10 6 6 6-6 6" />
    </BaseIcon>
  );
}

export function FitPinsIcon(props: IconProps) {
  return (
    <BaseIcon {...props}>
      <path d="M3 9V4a1 1 0 0 1 1-1h5m6 0h5a1 1 0 0 1 1 1v5m0 6v5a1 1 0 0 1-1 1h-5m-6 0H4a1 1 0 0 1-1-1v-5" />
      <circle cx="12" cy="12" r="3" />
    </BaseIcon>
  );
}

export function LayersIcon(props: IconProps) {
  return (
    <BaseIcon {...props}>
      <path d="m12 3 9 5-9 5-9-5 9-5Z" />
      <path d="m3 12 9 5 9-5M3 16l9 5 9-5" />
    </BaseIcon>
  );
}

export function MapIcon(props: IconProps) {
  return (
    <BaseIcon {...props}>
      <path d="M3 6.5 9 4l6 2.5L21 4v13.5L15 20l-6-2.5L3 20V6.5Z" />
      <path d="M9 4v13.5M15 6.5V20" />
    </BaseIcon>
  );
}

export function ListIcon(props: IconProps) {
  return (
    <BaseIcon {...props}>
      <path d="M8 6h12M8 12h12M8 18h12M4 6h.01M4 12h.01M4 18h.01" />
    </BaseIcon>
  );
}

export function RouteIcon(props: IconProps) {
  return (
    <BaseIcon {...props}>
      <circle cx="6" cy="18" r="2.5" />
      <circle cx="18" cy="6" r="2.5" />
      <path d="M8.5 18H13a3 3 0 0 0 0-6h-2a3 3 0 0 1 0-6h4.5" />
    </BaseIcon>
  );
}

export function InfoIcon(props: IconProps) {
  return (
    <BaseIcon {...props}>
      <circle cx="12" cy="12" r="9" />
      <path d="M12 11v5M12 8h.01" />
    </BaseIcon>
  );
}

export function ShoppingBagIcon(props: IconProps) {
  return (
    <BaseIcon {...props}>
      <path d="M6 8h12l-1 11a2 2 0 0 1-2 2H9a2 2 0 0 1-2-2L6 8Z" />
      <path d="M9 8V6a3 3 0 0 1 6 0v2" />
    </BaseIcon>
  );
}

export function TreePineIcon(props: IconProps) {
  return (
    <BaseIcon {...props}>
      <path d="m12 3-5 7h3l-4 6h12l-4-6h3l-5-7ZM12 16v5" />
    </BaseIcon>
  );
}

export function CalendarIcon(props: IconProps) {
  return (
    <BaseIcon {...props}>
      <rect x="3" y="5" width="18" height="16" rx="3" />
      <path d="M16 3v4M8 3v4M3 10h18" />
    </BaseIcon>
  );
}

export function ClockIcon(props: IconProps) {
  return (
    <BaseIcon {...props}>
      <circle cx="12" cy="12" r="9" />
      <path d="M12 7v5l3 2" />
    </BaseIcon>
  );
}

export function GlobeIcon(props: IconProps) {
  return (
    <BaseIcon {...props}>
      <circle cx="12" cy="12" r="9" />
      <path d="M3 12h18M12 3a14 14 0 0 1 0 18M12 3a14 14 0 0 0 0 18" />
    </BaseIcon>
  );
}

export function MapPinIcon(props: IconProps) {
  return (
    <BaseIcon {...props}>
      <path d="M12 21s-6.5-5.3-6.5-11a6.5 6.5 0 1 1 13 0c0 5.7-6.5 11-6.5 11Z" />
      <circle cx="12" cy="10" r="2.2" />
    </BaseIcon>
  );
}

export function TicketIcon(props: IconProps) {
  return (
    <BaseIcon {...props}>
      <path d="M4 7a2 2 0 0 1 2-2h12a2 2 0 0 1 2 2v3a2 2 0 0 0 0 4v3a2 2 0 0 1-2 2H6a2 2 0 0 1-2-2v-3a2 2 0 0 0 0-4V7Z" />
      <path d="M13 5v14" strokeDasharray="2.5 3" />
    </BaseIcon>
  );
}

export function EditIcon(props: IconProps) {
  return (
    <BaseIcon {...props}>
      <path d="M14.5 5.5 18.5 9.5M4 20l4.2-1 10.6-10.6a1.8 1.8 0 0 0 0-2.6l-.6-.6a1.8 1.8 0 0 0-2.6 0L5 15.8 4 20Z" />
    </BaseIcon>
  );
}

export function TrashIcon(props: IconProps) {
  return (
    <BaseIcon {...props}>
      <path d="M4 7h16M10 11v6M14 11v6M6 7l1 12a2 2 0 0 0 2 2h6a2 2 0 0 0 2-2l1-12M9 7V5a1 1 0 0 1 1-1h4a1 1 0 0 1 1 1v2" />
    </BaseIcon>
  );
}

export function SwapDaysIcon(props: IconProps) {
  return (
    <BaseIcon {...props}>
      <path d="M7 7h12l-3-3M17 17H5l3 3" />
    </BaseIcon>
  );
}

export function CopyIcon(props: IconProps) {
  return (
    <BaseIcon {...props}>
      <rect x="9" y="9" width="11" height="11" rx="2.5" />
      <path d="M15 9V6.5A2.5 2.5 0 0 0 12.5 4h-6A2.5 2.5 0 0 0 4 6.5v6A2.5 2.5 0 0 0 6.5 15H9" />
    </BaseIcon>
  );
}

export function CheckIcon(props: IconProps) {
  return (
    <BaseIcon {...props}>
      <path d="m5 12.5 4.5 4.5L19 7.5" />
    </BaseIcon>
  );
}

export function ExternalLinkIcon(props: IconProps) {
  return (
    <BaseIcon {...props}>
      <path d="M14 5h5v5M19 5l-9 9M10 6H7a2 2 0 0 0-2 2v9a2 2 0 0 0 2 2h9a2 2 0 0 0 2-2v-3" />
    </BaseIcon>
  );
}

export function SunIcon(props: IconProps) {
  return (
    <BaseIcon {...props}>
      <circle cx="12" cy="12" r="4" />
      <path d="M12 2.5v2M12 19.5v2M4.9 4.9l1.4 1.4M17.7 17.7l1.4 1.4M2.5 12h2M19.5 12h2M4.9 19.1l1.4-1.4M17.7 6.3l1.4-1.4" />
    </BaseIcon>
  );
}

export function CloudIcon(props: IconProps) {
  return (
    <BaseIcon {...props}>
      <path d="M17.5 19H9a7 7 0 1 1 6.71-9h1.79a4.5 4.5 0 1 1 0 9Z" />
    </BaseIcon>
  );
}

export function CloudSunIcon(props: IconProps) {
  return (
    <BaseIcon {...props}>
      <path d="M5.2 10.1a3 3 0 1 1 5.4-2.6" />
      <path d="M8 3.2v1.3M2.5 9h1.3M4.8 5.8l.9.9M11.2 5.8l-.9.9" />
      <path d="M17.5 19H10a5 5 0 1 1 4.8-6.4h2.7a3.2 3.2 0 1 1 0 6.4Z" />
    </BaseIcon>
  );
}

export function CloudFogIcon(props: IconProps) {
  return (
    <BaseIcon {...props}>
      <path d="M17.25 14.5H8.75a5.5 5.5 0 1 1 5.29-7h3.21a3.5 3.5 0 1 1 0 7Z" />
      <path d="M5 18h14M7 21h10" />
    </BaseIcon>
  );
}

export function CloudDrizzleIcon(props: IconProps) {
  return (
    <BaseIcon {...props}>
      <path d="M17.25 14.5H8.75a5.5 5.5 0 1 1 5.29-7h3.21a3.5 3.5 0 1 1 0 7Z" />
      <path d="M8.5 17.5l-.8 1.5M12.5 18.5l-.8 1.5M16.5 17.5l-.8 1.5" />
    </BaseIcon>
  );
}

export function CloudRainIcon(props: IconProps) {
  return (
    <BaseIcon {...props}>
      <path d="M17.25 14.5H8.75a5.5 5.5 0 1 1 5.29-7h3.21a3.5 3.5 0 1 1 0 7Z" />
      <path d="M8.5 17.5l-1.3 3M12.5 17.5l-1.3 3M16.5 17.5l-1.3 3" />
    </BaseIcon>
  );
}

export function CloudSnowIcon(props: IconProps) {
  return (
    <BaseIcon {...props}>
      <path d="M17.25 14.5H8.75a5.5 5.5 0 1 1 5.29-7h3.21a3.5 3.5 0 1 1 0 7Z" />
      <path d="M8.5 17.8h.01M12.5 19.6h.01M16.5 17.8h.01M10.5 21h.01M14.5 21h.01" />
    </BaseIcon>
  );
}

export function CloudLightningIcon(props: IconProps) {
  return (
    <BaseIcon {...props}>
      <path d="M17.25 14.5H8.75a5.5 5.5 0 1 1 5.29-7h3.21a3.5 3.5 0 1 1 0 7Z" />
      <path d="m12.5 14.5-2.2 3.5h3.2l-1.8 3.5" />
    </BaseIcon>
  );
}

export function SunriseIcon(props: IconProps) {
  return (
    <BaseIcon {...props}>
      <path d="M12 3v5M9.5 5.5 12 3l2.5 2.5" />
      <path d="M5 17h14M3 20h18" />
      <path d="M8 17a4 4 0 0 1 8 0" />
      <path d="M6.2 11.8l1 1M17.8 11.8l-1 1" />
    </BaseIcon>
  );
}

export function SunsetIcon(props: IconProps) {
  return (
    <BaseIcon {...props}>
      <path d="M12 8V3M9.5 5.5 12 8l2.5-2.5" />
      <path d="M5 17h14M3 20h18" />
      <path d="M8 17a4 4 0 0 1 8 0" />
      <path d="M6.2 11.8l1 1M17.8 11.8l-1 1" />
    </BaseIcon>
  );
}

export function WindIcon(props: IconProps) {
  return (
    <BaseIcon {...props}>
      <path d="M4 8h10a2.5 2.5 0 1 0-2.4-3.2M4 12h14a2.5 2.5 0 1 1-2.4 3.2M4 16h7.5a2 2 0 1 1-1.9 2.6" />
    </BaseIcon>
  );
}

export function DropletIcon(props: IconProps) {
  return (
    <BaseIcon {...props}>
      <path d="M12 3.2C12 3.2 6 10.2 6 14.5a6 6 0 0 0 12 0C18 10.2 12 3.2 12 3.2Z" />
    </BaseIcon>
  );
}

export function WeatherConditionIcon({
  icon,
  size = 18,
  ...props
}: IconProps & { icon: WeatherIconName }) {
  switch (icon) {
    case "sun":
      return <SunIcon size={size} {...props} />;
    case "cloud-sun":
      return <CloudSunIcon size={size} {...props} />;
    case "cloud":
      return <CloudIcon size={size} {...props} />;
    case "cloud-fog":
      return <CloudFogIcon size={size} {...props} />;
    case "cloud-drizzle":
      return <CloudDrizzleIcon size={size} {...props} />;
    case "cloud-rain":
      return <CloudRainIcon size={size} {...props} />;
    case "cloud-snow":
      return <CloudSnowIcon size={size} {...props} />;
    case "cloud-lightning":
      return <CloudLightningIcon size={size} {...props} />;
  }
}

export function MoonIcon(props: IconProps) {
  return (
    <BaseIcon {...props}>
      <path d="M20 14.5A8 8 0 0 1 9.5 4a8.2 8.2 0 1 0 10.5 10.5Z" />
    </BaseIcon>
  );
}

export function ContrastIcon(props: IconProps) {
  return (
    <BaseIcon {...props}>
      <circle cx="12" cy="12" r="9" />
      <path d="M12 3v18M12 7l4 4M12 12l5 5" />
    </BaseIcon>
  );
}

export function LogOutIcon(props: IconProps) {
  return (
    <BaseIcon {...props}>
      <path d="M10 17l5-5-5-5M15 12H4M15 4h3a2 2 0 0 1 2 2v12a2 2 0 0 1-2 2h-3" />
    </BaseIcon>
  );
}

export function DevicesIcon(props: IconProps) {
  return (
    <BaseIcon {...props}>
      <rect x="3" y="5" width="14" height="10" rx="2" />
      <path d="M7 19h6M10 15v4" />
      <rect x="15" y="10" width="6" height="9" rx="1.5" />
    </BaseIcon>
  );
}

export function MonitorIcon(props: IconProps) {
  return (
    <BaseIcon {...props}>
      <rect x="2" y="3" width="20" height="14" rx="2" />
      <path d="M12 17v4M7 21h10" />
    </BaseIcon>
  );
}

export function SmartphoneIcon(props: IconProps) {
  return (
    <BaseIcon {...props}>
      <rect x="5" y="2" width="14" height="20" rx="3" />
      <path d="M11 18h2" />
    </BaseIcon>
  );
}

export function ServerIcon(props: IconProps) {
  return (
    <BaseIcon {...props}>
      <rect x="3" y="3" width="18" height="7" rx="2" />
      <rect x="3" y="14" width="18" height="7" rx="2" />
      <path d="M7 6.5h.01M7 17.5h.01" />
    </BaseIcon>
  );
}

export function RefreshIcon(props: IconProps) {
  return (
    <BaseIcon {...props}>
      <path d="M20 12a8 8 0 1 1-2.3-5.6L20 8.5M20 4v4.5h-4.5" />
    </BaseIcon>
  );
}

export function AlertIcon(props: IconProps) {
  return (
    <BaseIcon {...props}>
      <path d="M12 3.5 21 19a1.5 1.5 0 0 1-1.3 2.2H4.3A1.5 1.5 0 0 1 3 19L12 3.5Z" />
      <path d="M12 9.5v4.5M12 17.5h.01" />
    </BaseIcon>
  );
}

export function WifiOffIcon(props: IconProps) {
  return (
    <BaseIcon {...props}>
      <path d="M3 3l18 18M8.5 16.5a5 5 0 0 1 7 0M5 12.5a10 10 0 0 1 5.2-2.6M15.4 10.4a10 10 0 0 1 3.6 2.1M12 20h.01" />
    </BaseIcon>
  );
}

export function CloseIcon(props: IconProps) {
  return (
    <BaseIcon {...props}>
      <path d="M6 6l12 12M18 6 6 18" />
    </BaseIcon>
  );
}

export function SearchIcon(props: IconProps) {
  return (
    <BaseIcon {...props}>
      <circle cx="11" cy="11" r="7" />
      <path d="m20 20-3.8-3.8" />
    </BaseIcon>
  );
}

export function EyeIcon(props: IconProps) {
  return (
    <BaseIcon {...props}>
      <path d="M2.5 12s3.5-6.5 9.5-6.5S21.5 12 21.5 12s-3.5 6.5-9.5 6.5S2.5 12 2.5 12Z" />
      <circle cx="12" cy="12" r="2.75" />
    </BaseIcon>
  );
}

export function EyeOffIcon(props: IconProps) {
  return (
    <BaseIcon {...props}>
      <path d="M3 3l18 18" />
      <path d="M10.6 6.2A9.8 9.8 0 0 1 12 5.5c6 0 9.5 6.5 9.5 6.5a16.5 16.5 0 0 1-3.3 4.1" />
      <path d="M6.7 6.7A16.5 16.5 0 0 0 2.5 12s3.5 6.5 9.5 6.5c1.5 0 2.9-.3 4.1-.9" />
      <path d="M9.9 9.9a3 3 0 0 0 4.2 4.2" />
    </BaseIcon>
  );
}

export function LockIcon(props: IconProps) {
  return (
    <BaseIcon {...props}>
      <rect x="5" y="11" width="14" height="10" rx="2.5" />
      <path d="M8 11V8a4 4 0 0 1 8 0v3" />
    </BaseIcon>
  );
}

export function NoteIcon(props: IconProps) {
  return (
    <BaseIcon {...props}>
      <path d="M6 4h12a2 2 0 0 1 2 2v9l-5 5H6a2 2 0 0 1-2-2V6a2 2 0 0 1 2-2Z" />
      <path d="M15 20v-5h5M8 9h8M8 13h5" />
    </BaseIcon>
  );
}

export function PlaneIcon(props: IconProps) {
  return (
    <BaseIcon {...props}>
      <path d="M21 16v-2l-8-5V3.8a1.3 1.3 0 0 0-2.6 0V9l-7.4 5v2l7.4-2.3V18l-2.2 1.7V21l3.5-1 3.5 1v-1.3L13 18v-4.3L21 16Z" />
    </BaseIcon>
  );
}

export function TrainIcon(props: IconProps) {
  return (
    <BaseIcon {...props}>
      <rect x="6" y="4" width="12" height="13" rx="3" />
      <path d="M6 11h12M9 14h.01M15 14h.01M8 17l-2 3M16 17l2 3" />
    </BaseIcon>
  );
}

export function BedIcon(props: IconProps) {
  return (
    <BaseIcon {...props}>
      <path d="M3 18v-7a2 2 0 0 1 2-2h14a2 2 0 0 1 2 2v7M3 15h18M7 9V7a1.5 1.5 0 0 1 1.5-1.5h2A1.5 1.5 0 0 1 12 7v2" />
    </BaseIcon>
  );
}

export function UtensilsIcon(props: IconProps) {
  return (
    <BaseIcon {...props}>
      <path d="M6 3v7a2.5 2.5 0 0 0 2.5 2.5V21M9 3v6M12 3v7a2.5 2.5 0 0 1-3.5 2.5M17 3v18M17 3c2 1.5 2.5 4 2.5 7H17" />
    </BaseIcon>
  );
}

export function CompassIcon(props: IconProps) {
  return (
    <BaseIcon {...props}>
      <circle cx="12" cy="12" r="9" />
      <path d="m15.5 8.5-2.2 5.2-5.2 2.2 2.2-5.2 5.2-2.2Z" />
    </BaseIcon>
  );
}

export function BookmarkIcon({ filled = false, ...props }: IconProps & { filled?: boolean }) {
  return (
    <BaseIcon {...props} fill={filled ? "currentColor" : "none"}>
      <path d="M7 4h10a1.5 1.5 0 0 1 1.5 1.5V20l-6.5-4-6.5 4V5.5A1.5 1.5 0 0 1 7 4Z" />
    </BaseIcon>
  );
}

export function HeartIcon({ filled = false, ...props }: IconProps & { filled?: boolean }) {
  return (
    <BaseIcon {...props} fill={filled ? "currentColor" : "none"}>
      <path d="M12 20.4c-.3 0-.6-.1-.8-.3C7.2 16.7 4 13.8 4 9.9 4 7.1 6.1 5 8.8 5c1.4 0 2.6.7 3.2 1.7.6-1 1.8-1.7 3.2-1.7C17.9 5 20 7.1 20 9.9c0 3.9-3.2 6.8-7.2 10.2-.2.2-.5.3-.8.3Z" />
    </BaseIcon>
  );
}

export function MoreIcon(props: IconProps) {
  return (
    <BaseIcon {...props}>
      <circle cx="5" cy="12" r="1" />
      <circle cx="12" cy="12" r="1" />
      <circle cx="19" cy="12" r="1" />
    </BaseIcon>
  );
}

export function UserIcon(props: IconProps) {
  return (
    <BaseIcon {...props}>
      <circle cx="12" cy="8" r="4" />
      <path d="M5 20a7 7 0 0 1 14 0" />
    </BaseIcon>
  );
}

export function UsersIcon(props: IconProps) {
  return (
    <BaseIcon {...props}>
      <circle cx="9" cy="8.5" r="3.5" />
      <path d="M3 20a6 6 0 0 1 12 0" />
      <circle cx="17" cy="9.5" r="2.5" />
      <path d="M16.5 14.5A5 5 0 0 1 21 19.5" />
    </BaseIcon>
  );
}

export function UserPlusIcon(props: IconProps) {
  return (
    <BaseIcon {...props}>
      <circle cx="9" cy="7.5" r="3.75" />
      <path d="M2.5 20v-1.5A5.5 5.5 0 0 1 8 13h2a5.5 5.5 0 0 1 5.5 5.5V20" />
      <path d="M19 8v6M16 11h6" />
    </BaseIcon>
  );
}

export function ShieldIcon(props: IconProps) {
  return (
    <BaseIcon {...props}>
      <path d="M12 3 5 6v6c0 4.5 3 7.8 7 9 4-1.2 7-4.5 7-9V6l-7-3Z" />
      <path d="m9.5 12 1.8 1.8 3.5-3.8" />
    </BaseIcon>
  );
}

export function LinkIcon(props: IconProps) {
  return (
    <BaseIcon {...props}>
      <path d="M10 13a4.5 4.5 0 0 0 6.4 0l2.1-2.1a4.5 4.5 0 0 0-6.4-6.4L10.8 5.8" />
      <path d="M14 11a4.5 4.5 0 0 0-6.4 0l-2.1 2.1a4.5 4.5 0 1 0 6.4 6.4l1.3-1.3" />
    </BaseIcon>
  );
}

export function KeyIcon(props: IconProps) {
  return (
    <BaseIcon {...props}>
      <circle cx="8" cy="14" r="4" />
      <path d="m11 11 9-9M17 5l2.5 2.5M14.5 7.5 17 10" />
    </BaseIcon>
  );
}

export function WalkIcon(props: IconProps) {
  return (
    <BaseIcon {...props}>
      <circle cx="13" cy="5" r="2" />
      <path d="m10 21 1.5-5.5L9 13l1.5-4.5 3.5 1.5 2.5 2M15 21l-1.5-5-2-2" />
    </BaseIcon>
  );
}

export function BikeIcon(props: IconProps) {
  return (
    <BaseIcon {...props}>
      <circle cx="6" cy="17" r="3" />
      <circle cx="18" cy="17" r="3" />
      <path d="M6 17 10 9h4l4 8M10 9l2 8h-1M14 6h3" />
    </BaseIcon>
  );
}

export function CarIcon(props: IconProps) {
  return (
    <BaseIcon {...props}>
      <path d="M5 11 7 6h10l2 5M4 11h16v6H4v-6ZM6 17v2M18 17v2M7.5 14h.01M16.5 14h.01" />
    </BaseIcon>
  );
}

export function DirectionsIcon(props: IconProps) {
  return (
    <BaseIcon {...props}>
      <path d="M12 3 21 12l-9 9-9-9 9-9Z" />
      <path d="M9.5 14v-2a1.5 1.5 0 0 1 1.5-1.5h4.5M13.5 8.5l2 2-2 2" />
    </BaseIcon>
  );
}

export function FolderIcon(props: IconProps) {
  return (
    <BaseIcon {...props}>
      <path d="M3 7a2 2 0 0 1 2-2h4l2 2h8a2 2 0 0 1 2 2v8a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2V7Z" />
    </BaseIcon>
  );
}

export function SlidersIcon(props: IconProps) {
  return (
    <BaseIcon {...props}>
      <path d="M4 7h4m5 0h7M4 17h9m5 0h2" />
      <circle cx="10.5" cy="7" r="2.5" />
      <circle cx="15.5" cy="17" r="2.5" />
    </BaseIcon>
  );
}

export function SettingsIcon(props: IconProps) {
  return (
    <BaseIcon {...props}>
      <circle cx="12" cy="12" r="3" />
      <path d="M19.4 15a1.65 1.65 0 0 0 .33 1.82l.06.06a2 2 0 1 1-2.83 2.83l-.06-.06a1.65 1.65 0 0 0-1.82-.33 1.65 1.65 0 0 0-1 1.51V21a2 2 0 1 1-4 0v-.09a1.65 1.65 0 0 0-1-1.51 1.65 1.65 0 0 0-1.82.33l-.06.06a2 2 0 1 1-2.83-2.83l.06-.06a1.65 1.65 0 0 0 .33-1.82 1.65 1.65 0 0 0-1.51-1H3a2 2 0 1 1 0-4h.09a1.65 1.65 0 0 0 1.51-1 1.65 1.65 0 0 0-.33-1.82l-.06-.06a2 2 0 1 1 2.83-2.83l.06.06a1.65 1.65 0 0 0 1.82.33h.08a1.65 1.65 0 0 0 1-1.51V3a2 2 0 1 1 4 0v.09a1.65 1.65 0 0 0 1 1.51h.08a1.65 1.65 0 0 0 1.82-.33l.06-.06a2 2 0 1 1 2.83 2.83l-.06.06a1.65 1.65 0 0 0-.33 1.82v.08a1.65 1.65 0 0 0 1.51 1H21a2 2 0 1 1 0 4h-.09a1.65 1.65 0 0 0-1.51 1Z" />
    </BaseIcon>
  );
}

export function ShareIcon(props: IconProps) {
  return (
    <BaseIcon {...props}>
      <circle cx="18" cy="5" r="2.5" />
      <circle cx="6" cy="12" r="2.5" />
      <circle cx="18" cy="19" r="2.5" />
      <path d="m8.3 10.8 7.4-4.5M8.3 13.2l7.4 4.5" />
    </BaseIcon>
  );
}

export function MailIcon(props: IconProps) {
  return (
    <BaseIcon {...props}>
      <rect x="3" y="5" width="18" height="14" rx="2.5" />
      <path d="m4 7 8 6 8-6" />
    </BaseIcon>
  );
}

export function DownloadIcon(props: IconProps) {
  return (
    <BaseIcon {...props}>
      <path d="M12 4v11m0 0-4-4m4 4 4-4M4 19h16" />
    </BaseIcon>
  );
}

export function WhatsAppIcon(props: IconProps) {
  return (
    <BaseIcon {...props}>
      <path d="M20 11.6a8 8 0 0 1-11.9 7L4 20l1.4-4A8 8 0 1 1 20 11.6Z" />
      <path d="M9.5 9.2c.2-.4.5-.5.8-.3l1.1.8c.2.2.2.5 0 .8l-.5.6c.5.9 1.2 1.6 2.1 2.1l.6-.5c.3-.2.6-.2.8 0l.8 1.1c.2.3.1.6-.3.8-.8.5-2 .3-3.4-.6-1.4-.9-2.5-2.1-3-3.5-.3-.8-.2-1.1 0-1.3Z" />
    </BaseIcon>
  );
}

export function InstagramIcon(props: IconProps) {
  return (
    <BaseIcon {...props}>
      <rect x="3.5" y="3.5" width="17" height="17" rx="5" />
      <circle cx="12" cy="12" r="3.8" />
      <circle cx="17.2" cy="6.8" r="0.7" fill="currentColor" />
    </BaseIcon>
  );
}

export function TelegramIcon(props: IconProps) {
  return (
    <BaseIcon {...props}>
      <path d="m21 4-3.2 15.2c-.2 1-.9 1.2-1.8.7l-4.9-3.6-2.4 2.3c-.3.3-.5.5-1 .5l.4-5.1L17.4 5.5c.4-.4-.1-.6-.6-.2L5.3 12.6.6 11.1c-1-.3-1-1 .2-1.5L19.6 2.4c.9-.3 1.6.2 1.4 1.6Z" />
    </BaseIcon>
  );
}

export function BusIcon(props: IconProps) {
  return (
    <BaseIcon {...props}>
      <rect x="4" y="4" width="16" height="14" rx="2.5" />
      <path d="M4 11h16M7 15h.01M17 15h.01M7 18v2M17 18v2" />
    </BaseIcon>
  );
}

export function BoatIcon(props: IconProps) {
  return (
    <BaseIcon {...props}>
      <path d="M5 13 7 7h10l2 6M3 16c1.5 1.2 3 1.2 4.5 0s3-1.2 4.5 0 3 1.2 4.5 0 3-1.2 4.5 0M12 7V4" />
    </BaseIcon>
  );
}

export function TransportModeIcon({
  mode,
  size = 18,
  ...props
}: IconProps & { mode?: TransportMode | null }) {
  switch (mode) {
    case "plane":
      return <PlaneIcon size={size} {...props} />;
    case "train":
      return <TrainIcon size={size} {...props} />;
    case "bus":
      return <BusIcon size={size} {...props} />;
    case "boat":
      return <BoatIcon size={size} {...props} />;
    case "car":
      return <CarIcon size={size} {...props} />;
    case "custom":
    case "unspecified":
    default:
      return <RouteIcon size={size} {...props} />;
  }
}

export function BookingCategoryIcon({
  category,
  size = 18,
  ...props
}: IconProps & { category: BookingCategory | StopCategory }) {
  switch (category) {
    case "stay":
    case "lodging":
      return <BedIcon size={size} {...props} />;
    case "transport":
    case "flight":
      return <PlaneIcon size={size} {...props} />;
    case "transit":
      return <TrainIcon size={size} {...props} />;
    case "food":
      return <UtensilsIcon size={size} {...props} />;
    case "activity":
      return <CompassIcon size={size} {...props} />;
    case "other":
    default:
      return <BookmarkIcon size={size} {...props} />;
  }
}

export function CategoryIcon({
  category,
  size = 18,
  ...props
}: IconProps & { category: StopCategory }) {
  switch (category) {
    case "flight":
      return <PlaneIcon size={size} {...props} />;
    case "transit":
      return <TrainIcon size={size} {...props} />;
    case "lodging":
      return <BedIcon size={size} {...props} />;
    case "food":
      return <UtensilsIcon size={size} {...props} />;
    case "activity":
    case "other":
      return <CompassIcon size={size} {...props} />;
  }
}

export function PoiSymbolIcon({
  symbol,
  size = 20,
  ...props
}: IconProps & { symbol?: SymbolName }) {
  if (!symbol || !symbols[symbol]) {
    return <MapPinIcon size={size} {...props} />;
  }
  return (
    <BaseIcon size={size} {...props}>
      <path d={symbols[symbol].path} />
    </BaseIcon>
  );
}
