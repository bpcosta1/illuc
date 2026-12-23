const credits: Record<string, string> = {
  "Powered by Geoapify": "https://www.geoapify.com/",
  "OpenFreeMap": "https://openfreemap.org/",
  "© OpenMapTiles": "https://openmaptiles.org/",
  "© OpenStreetMap contributors": "https://www.openstreetmap.org/copyright",
};

export function Attribution({ labels }: { labels?: string[] }) {
  if (!labels?.length) return null;
  return (
    <small className="map-attribution">
      {[...new Set(labels)].map((label, index) => (
        <span key={label}>
          {index > 0 && " · "}
          {Object.hasOwn(credits, label)
            ? <a href={credits[label]} target="_blank" rel="noopener noreferrer">{label}</a>
            : label}
        </span>
      ))}
    </small>
  );
}
