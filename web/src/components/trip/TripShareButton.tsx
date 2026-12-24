import { useEffect, useState } from "react";
import type { TripSnapshot } from "../../api/types";
import { useAuth } from "../../lib/auth";
import { UserPlusIcon, UsersIcon } from "../Icons";

function initials(name: string) {
  return name
    .trim()
    .split(/\s+/)
    .slice(0, 2)
    .map((word) => word[0] ?? "")
    .join("")
    .toUpperCase();
}

export function TripShareButton({ trip, onClick }: { trip: TripSnapshot["trip"]; onClick: () => void }) {
  const { api, user } = useAuth();
  const [names, setNames] = useState<string[]>([]);
  const owner = trip.role === "owner";
  const label = owner ? "Share trip" : "Trip members";
  const count = trip.memberCount || 1;

  useEffect(() => {
    if (count < 2) return;
    let active = true;
    void api.listTripMembers(trip.id).then(({ members }) => {
      if (!active) return;
      const ordered = [...members].sort((a, b) => (a.role === "owner" ? -1 : b.role === "owner" ? 1 : 0));
      setNames(ordered.map(({ user: member }) => member.displayName || member.username));
    }).catch(() => {
      if (active) setNames([]);
    });
    return () => { active = false; };
  }, [api, trip.id, trip.revision, count]);

  const fallbackName = trip.owner?.displayName || trip.owner?.username || user?.displayName || user?.username || "Me";
  const loaded = count > 1 && names.length === count;
  const shown = loaded ? names.slice(0, count > 3 ? 2 : 3) : [fallbackName];
  const overflow = count > shown.length ? count - shown.length : 0;

  return (
    <button className="trip-share" type="button" onClick={onClick} aria-label={label} title={label}>
      <span className="member-stack" aria-hidden="true">
        {shown.map((name, i) => (
          <span key={`${name}-${i}`} title={name}>{initials(name)}</span>
        ))}
        {overflow > 0 && <span>+{overflow}</span>}
      </span>
      <span className="trip-header-btn">
        {owner ? <UserPlusIcon size={17} /> : <UsersIcon size={17} />}
        <span className="hide-on-phone">{owner ? "Share" : "Members"}</span>
      </span>
    </button>
  );
}
