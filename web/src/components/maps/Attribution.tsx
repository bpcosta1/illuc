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

export function MapStyleCredits({ dark = false }: { dark?: boolean }) {
  return (
    <small className="map-attribution map-style-credits">
      Style: {dark && <><a href="https://github.com/hyperknot/openfreemap-styles/blob/main/styles/dark/LICENSE.md" target="_blank" rel="noopener noreferrer">OpenFreeMap Dark design (CC BY 4.0)</a> · </>}
      <a href="https://github.com/hyperknot/openfreemap-styles/blob/main/styles/liberty/LICENSE.md" target="_blank" rel="noopener noreferrer">OSM Liberty style license</a>
    </small>
  );
}
