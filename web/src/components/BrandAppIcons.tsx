import type { SVGProps } from "react";

type LogoProps = Omit<SVGProps<SVGSVGElement>, "width" | "height"> & {
  size?: number;
};

/** Full-color circular WhatsApp brand badge. */
export function WhatsAppBrandLogo({ size = 52, ...props }: LogoProps) {
  return (
    <svg width={size} height={size} viewBox="0 0 56 56" fill="none" aria-hidden="true" {...props}>
      <circle cx="28" cy="28" r="28" fill="#25D366" />
      <path
        fill="#FFFFFF"
        fillRule="evenodd"
        clipRule="evenodd"
        d="M28.1 13.5c-7.9 0-14.3 6.4-14.3 14.3 0 2.6.7 5.2 2 7.4l-2.1 7.6 7.8-2c2.1 1.1 4.4 1.7 6.6 1.7 7.9 0 14.3-6.4 14.3-14.3s-6.4-14.7-14.3-14.7Zm0 26.5c-2.1 0-4.2-.6-6-1.7l-.4-.3-4.6 1.2 1.2-4.5-.3-.4c-1.2-1.9-1.8-4.1-1.8-6.4 0-6.5 5.3-11.8 11.9-11.8 6.5 0 11.8 5.3 11.8 11.9 0 6.6-5.3 12-11.8 12Zm6.5-8.9c-.4-.2-2.1-1-2.4-1.2-.3-.1-.6-.2-.8.2-.2.4-.9 1.2-1.1 1.4-.2.2-.4.3-.8.1-.4-.2-1.5-.6-2.9-1.8-1.1-1-1.8-2.1-2-2.5-.2-.4 0-.6.2-.8.2-.2.4-.4.5-.6.2-.2.2-.4.4-.6.1-.2.1-.4 0-.6-.1-.2-.8-2-1.1-2.7-.3-.7-.6-.6-.8-.6h-.7c-.2 0-.6.1-1 .5-.3.4-1.3 1.3-1.3 3.1s1.3 3.6 1.5 3.8c.2.2 2.6 4 6.3 5.6.9.4 1.6.6 2.1.8.9.3 1.7.2 2.3.1.7-.1 2.1-.9 2.4-1.7.3-.8.3-1.5.2-1.7-.1-.2-.3-.3-.7-.4Z"
      />
    </svg>
  );
}

/** Full-color circular Google Gmail brand badge. */
export function GmailBrandLogo({ size = 52, ...props }: LogoProps) {
  return (
    <svg width={size} height={size} viewBox="0 0 56 56" fill="none" aria-hidden="true" {...props}>
      <circle cx="28" cy="28" r="27.5" fill="#FFFFFF" stroke="#E5E7EB" />
      <g transform="translate(13, 16)">
        <path
          d="M2 22h4.5V11.2L0 6.3V20c0 1.1.9 2 2 2Z"
          fill="#4285F4"
        />
        <path
          d="M23.5 22H28c1.1 0 2-.9 2-2V6.3l-6.5 4.9V22Z"
          fill="#34A853"
        />
        <path
          d="M23.5 2.7v8.5L30 6.3V3.8c0-2.5-2.8-3.9-4.8-2.4l-1.7 1.3Z"
          fill="#FBBC04"
        />
        <path
          d="M6.5 11.2V2.7L15 9.1l8.5-6.4v8.5L15 17.6l-8.5-6.4Z"
          fill="#EA4335"
        />
        <path
          d="M0 3.8v2.5l6.5 4.9V2.7L4.8 1.4C2.8-.1 0 1.3 0 3.8Z"
          fill="#C5221F"
        />
      </g>
    </svg>
  );
}

/** Full-color circular Telegram brand badge. */
export function TelegramBrandLogo({ size = 52, ...props }: LogoProps) {
  return (
    <svg width={size} height={size} viewBox="0 0 56 56" fill="none" aria-hidden="true" {...props}>
      <defs>
        <linearGradient id="illuc-tg-bg" x1="28" y1="0" x2="28" y2="56" gradientUnits="userSpaceOnUse">
          <stop offset="0%" stopColor="#37AEE2" />
          <stop offset="100%" stopColor="#1E96C8" />
        </linearGradient>
      </defs>
      <circle cx="28" cy="28" r="28" fill="url(#illuc-tg-bg)" />
      <path
        d="M39.6 17.4c.4-1.5-.9-2.2-2.2-1.7L14.5 24.5c-1.5.6-1.5 1.5-.3 1.9l5.8 1.8 13.5-8.5c.6-.4 1.2-.2.7.2L23.3 29.8l-.4 6c.6 0 .9-.3 1.2-.6l2.9-2.8 6 4.4c1.1.6 1.9.3 2.2-1l4.4-18.4Z"
        fill="#FFFFFF"
      />
    </svg>
  );
}

/** Full-color circular Email app badge. */
export function MailBrandLogo({ size = 52, ...props }: LogoProps) {
  return (
    <svg width={size} height={size} viewBox="0 0 56 56" fill="none" aria-hidden="true" {...props}>
      <defs>
        <linearGradient id="illuc-mail-bg" x1="28" y1="0" x2="28" y2="56" gradientUnits="userSpaceOnUse">
          <stop offset="0%" stopColor="#28A0F6" />
          <stop offset="100%" stopColor="#0B6CE8" />
        </linearGradient>
      </defs>
      <circle cx="28" cy="28" r="28" fill="url(#illuc-mail-bg)" />
      <rect x="14.5" y="18.5" width="27" height="19" rx="3.5" fill="#FFFFFF" />
      <path
        d="M15.8 20.3 28 29.2l12.2-8.9"
        stroke="#0B6CE8"
        strokeWidth="2.4"
        strokeLinecap="round"
        strokeLinejoin="round"
      />
    </svg>
  );
}

/** Editorial PDF document emblem with crimson ribbon badge. */
export function PdfDocumentBadge({ size = 38, ...props }: LogoProps) {
  return (
    <svg width={size} height={size} viewBox="0 0 40 40" fill="none" aria-hidden="true" {...props}>
      <path
        d="M9 5.5A3.5 3.5 0 0 1 12.5 2h11.6L32 9.9V34.5A3.5 3.5 0 0 1 28.5 38h-16A3.5 3.5 0 0 1 9 34.5v-29Z"
        fill="#FFFFFF"
        stroke="#E4E4E7"
        strokeWidth="1.5"
      />
      <path
        d="M24 2v5.4A2.6 2.6 0 0 0 26.6 10H32"
        fill="#F4F4F5"
        stroke="#E4E4E7"
        strokeWidth="1.4"
        strokeLinejoin="round"
      />
      <rect x="5" y="20" width="23" height="11.5" rx="3" fill="#DC2626" />
      <text
        x="16.5"
        y="28.3"
        textAnchor="middle"
        fill="#FFFFFF"
        fontSize="7.4"
        fontWeight="700"
        fontFamily="Inter, system-ui, sans-serif"
        letterSpacing="0.4"
      >
        PDF
      </text>
    </svg>
  );
}
