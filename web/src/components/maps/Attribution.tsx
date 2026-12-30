const credits: Record<string, string> = {
  "Powered by Geoapify": "https://www.geoapify.com/",
  "OpenFreeMap": "https://openfreemap.org/",
  "© OpenMapTiles": "https://openmaptiles.org/",
  "© OpenStreetMap contributors": "https://www.openstreetmap.org/copyright",
  "Wikipedia": "https://www.wikipedia.org/",
  "Wikimedia Commons": "https://commons.wikimedia.org/",
  "Wikidata": "https://www.wikidata.org/",
  "Transitous": "https://transitous.org/sources/",
};

const mapAttributionClass =
  "map-attribution text-text-secondary block text-[0.6875rem] leading-[1.4] wrap-anywhere [&_a]:text-inherit [&_a]:underline [&_a]:underline-offset-[2px]";

function Credit({ label }: { label: string }) {
  const foodUrl = /^Local food tip source: (https:\/\/[^\s]+)$/.exec(label)?.[1];
  const href = foodUrl ?? (Object.hasOwn(credits, label) ? credits[label] : undefined);
  return href
    ? <a href={href} target="_blank" rel="noopener noreferrer">{foodUrl ? "Local food tip source" : label}</a>
    : label;
}

export function Attribution({ labels }: { labels?: string[] }) {
  if (!labels?.length) return null;
  return (
    <small className={mapAttributionClass}>
      {[...new Set(labels)].map((label, index) => (
        <span key={label}>
          {index > 0 && " · "}
          <Credit label={label} />
        </span>
      ))}
    </small>
  );
}

export function MapStyleCredits({ dark = false }: { dark?: boolean }) {
  return (
    <small className={`${mapAttributionClass} map-style-credits border-t [border-top-style:solid] border-t-[rgb(255_255_255_/_24%)] pt-0.5`}>
      Style: {dark && <><a href="https://github.com/hyperknot/openfreemap-styles/blob/main/styles/dark/LICENSE.md" target="_blank" rel="noopener noreferrer">OpenFreeMap Dark design (CC BY 4.0)</a> · </>}
      <a href="https://github.com/hyperknot/openfreemap-styles/blob/main/styles/liberty/LICENSE.md" target="_blank" rel="noopener noreferrer">OSM Liberty style license</a>
    </small>
  );
}
