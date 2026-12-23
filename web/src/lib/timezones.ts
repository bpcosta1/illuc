import { ISO_COUNTRIES, RAW_TIME_ZONES } from "./timezonesData";
import { getAvailableTimeZones, isValidIanaTimeZone, parseIsoDateParts } from "./dates";

export interface TimeZoneEntry {
  /** Valid IANA time zone identifier, e.g. "Europe/Warsaw" or "UTC". */
  id: string;
  /** Friendly city or place name, e.g. "Warsaw", "São Paulo", "UTC". */
  city: string;
  /** Friendly country or territory name, e.g. "Poland", "United States". Empty for UTC. */
  country: string;
  /** ISO 3166-1 alpha-2 country code, e.g. "PL". Empty for UTC. */
  countryCode: string;
  /** Primary display label, e.g. "Warsaw, Poland" or "UTC". */
  label: string;
  /** Optional disambiguation note for multi-zone countries, e.g. "Eastern Time", "Canary Islands". */
  regionDetail: string;
  /** Extra searchable city, local, country, and abbreviation aliases. */
  aliases: readonly string[];
  /** Higher values break ties in favor of major/primary travel zones. */
  priority: number;
  // Pre-normalized fields for fast search
  normId: string;
  normIdCity: string;
  normCity: string;
  normCountry: string;
  normCountryCode: string;
  normRegion: string;
  normAliases: readonly string[];
  normCityWords: readonly string[];
  normCountryWords: readonly string[];
  normAliasWords: readonly string[];
  normRegionWords: readonly string[];
}

export interface TimeZoneOffsetInfo {
  offsetMinutes: number;
  offsetLabel: string;
}

export interface TimeZoneSearchResult {
  entry: TimeZoneEntry;
  offsetMinutes: number;
  offsetLabel: string;
  score: number;
}

const NON_DECOMPOSING_MAP: Readonly<Record<string, string>> = {
  "\u0142": "l", // ł
  "\u0141": "l", // Ł
  "\u00f8": "o", // ø
  "\u00d8": "o", // Ø
  "\u0111": "d", // đ
  "\u0110": "d", // Đ
  "\u00f0": "d", // ð
  "\u00d0": "d", // Ð
  "\u00df": "ss", // ß
  "\u1e9e": "ss", // ẞ
  "\u00e6": "ae", // æ
  "\u00c6": "ae", // Æ
  "\u0153": "oe", // œ
  "\u0152": "oe", // Œ
  "\u00fe": "th", // þ
  "\u00de": "th", // Þ
  "\u0131": "i", // ı
  "\u0130": "i", // İ
};

const NON_DECOMPOSING_RE = /[\u0142\u0141\u00f8\u00d8\u0111\u0110\u00f0\u00d0\u00df\u1e9e\u00e6\u00c6\u0153\u0152\u00fe\u00de\u0131\u0130]/g;

export function normalizeSearchText(input: string): string {
  return input
    .replace(NON_DECOMPOSING_RE, (ch) => NON_DECOMPOSING_MAP[ch] ?? ch)
    .normalize("NFD")
    .replace(/[\u0300-\u036f]/g, "")
    .toLowerCase()
    .replace(/['’.,()]/g, " ")
    .replace(/[_-]+/g, " ")
    .replace(/\s+/g, " ")
    .trim();
}

function splitWords(normalized: string): string[] {
  if (!normalized) return [];
  return normalized.split(/[\s/]+/).filter(Boolean);
}

const CITY_DISPLAY_OVERRIDES: Readonly<Record<string, string>> = {
  UTC: "UTC",
  "America/Sao_Paulo": "São Paulo",
  "America/Belem": "Belém",
  "America/Maceio": "Maceió",
  "America/Santarem": "Santarém",
  "America/Cuiaba": "Cuiabá",
  "America/Bogota": "Bogotá",
  "America/Cancun": "Cancún",
  "America/Merida": "Mérida",
  "America/Mazatlan": "Mazatlán",
  "America/Ciudad_Juarez": "Ciudad Juárez",
  "America/Bahia_Banderas": "Bahía de Banderas",
  "America/Mexico_City": "Mexico City",
  "America/St_Johns": "St. John's",
  "America/St_Thomas": "St. Thomas",
  "America/St_Lucia": "St. Lucia",
  "America/St_Kitts": "St. Kitts",
  "America/St_Vincent": "St. Vincent",
  "America/St_Barthelemy": "St. Barthélemy",
  "America/Port-au-Prince": "Port-au-Prince",
  "America/Argentina/Buenos_Aires": "Buenos Aires",
  "America/Argentina/Cordoba": "Córdoba",
  "America/Argentina/Tucuman": "Tucumán",
  "America/Argentina/Rio_Gallegos": "Río Gallegos",
  "America/Asuncion": "Asunción",
  "America/Curacao": "Curaçao",
  "America/Indiana/Indianapolis": "Indianapolis",
  "America/Kentucky/Louisville": "Louisville",
  "Europe/Zurich": "Zürich",
  "Europe/Chisinau": "Chișinău",
  "Europe/Busingen": "Büsingen",
  "Europe/Mariehamn": "Mariehamn",
  "Atlantic/Canary": "Canary Islands",
  "Atlantic/Azores": "Azores",
  "Atlantic/Madeira": "Madeira",
  "Atlantic/Reykjavik": "Reykjavík",
  "Atlantic/Faroe": "Faroe Islands",
  "Atlantic/Cape_Verde": "Cape Verde",
  "Asia/Ho_Chi_Minh": "Ho Chi Minh City",
  "Indian/Reunion": "Réunion",
  "Indian/Maldives": "Maldives",
  "Indian/Mauritius": "Mauritius",
  "Africa/Lome": "Lomé",
  "Africa/Sao_Tome": "São Tomé",
  "Pacific/Noumea": "Nouméa",
  "Pacific/Galapagos": "Galápagos",
  "Pacific/Easter": "Easter Island",
};

const REGION_DETAIL_OVERRIDES: Readonly<Record<string, string>> = {
  "America/New_York": "Eastern Time",
  "America/Chicago": "Central Time",
  "America/Denver": "Mountain Time",
  "America/Los_Angeles": "Pacific Time",
  "America/Phoenix": "Arizona (no DST)",
  "America/Anchorage": "Alaska Time",
  "Pacific/Honolulu": "Hawaii Time",
  "America/Toronto": "Eastern Time",
  "America/Vancouver": "Pacific Time",
  "America/Edmonton": "Mountain Time",
  "America/Winnipeg": "Central Time",
  "America/Halifax": "Atlantic Time",
  "America/St_Johns": "Newfoundland Time",
  "America/Sao_Paulo": "Southeast & Brasilia",
  "America/Manaus": "Amazonas",
  "Europe/Lisbon": "Mainland",
  "Atlantic/Madeira": "Madeira Islands",
  "Atlantic/Azores": "Azores",
  "Europe/Madrid": "Mainland",
  "Atlantic/Canary": "Canary Islands",
  "Europe/Berlin": "Most of Germany",
  "Europe/Kyiv": "Most of Ukraine",
  "Asia/Shanghai": "Beijing & Mainland",
  "Australia/Sydney": "New South Wales",
  "Australia/Melbourne": "Victoria",
  "Australia/Brisbane": "Queensland",
  "Australia/Perth": "Western Australia",
  "Australia/Adelaide": "South Australia",
  "Australia/Darwin": "Northern Territory",
  "Australia/Hobart": "Tasmania",
  "Pacific/Auckland": "Mainland",
  "America/Mexico_City": "Central Mexico",
  "America/Cancun": "Quintana Roo",
  "America/Tijuana": "Baja California",
  "Asia/Jakarta": "Western Indonesia (Java)",
  "Asia/Makassar": "Central Indonesia (Bali)",
  "Asia/Jayapura": "Eastern Indonesia (Papua)",
};

const COUNTRY_ALIASES: Readonly<Record<string, readonly string[]>> = {
  PL: ["Polska", "Polish"],
  GB: ["UK", "U.K.", "Britain", "Great Britain", "England", "Scotland", "Wales", "Northern Ireland", "British"],
  US: ["USA", "U.S.", "U.S.A.", "America", "United States of America"],
  DE: ["Deutschland", "German"],
  ES: ["España", "Espana", "Spanish"],
  FR: ["Français", "French"],
  IT: ["Italia", "Italian"],
  PT: ["Portuguesa", "Portuguese"],
  BR: ["Brasil", "Brazilian"],
  CH: ["Schweiz", "Suisse", "Svizzera", "Swiss"],
  AT: ["Österreich", "Osterreich", "Austrian"],
  NL: ["Holland", "Nederland", "Dutch"],
  BE: ["België", "Belgique", "Belgian"],
  CZ: ["Czechia", "Česko", "Cesko", "Czech"],
  SK: ["Slovensko", "Slovak"],
  HU: ["Magyarország", "Magyarorszag", "Hungarian"],
  RO: ["România", "Romanian"],
  HR: ["Hrvatska", "Croatian"],
  GR: ["Hellas", "Ελλάδα", "Greek"],
  SE: ["Sverige", "Swedish"],
  NO: ["Norge", "Norwegian"],
  DK: ["Danmark", "Danish"],
  FI: ["Suomi", "Finnish"],
  IS: ["Ísland", "Island", "Icelandic"],
  IE: ["Éire", "Eire", "Irish"],
  TR: ["Türkiye", "Turkiye", "Turkish"],
  JP: ["Nihon", "Nippon", "Japanese"],
  KR: ["Korea", "Republic of Korea", "ROK", "Korean"],
  CN: ["PRC", "Chinese"],
  IN: ["Bharat", "Indian"],
  AE: ["UAE", "U.A.E.", "Emirates"],
  ZA: ["RSA", "South African"],
  NZ: ["Aotearoa", "Kiwi"],
  MX: ["México", "Mexican"],
  PE: ["Perú", "Peruvian"],
  UA: ["Ukrayina", "Ukrainian"],
  VN: ["Việt Nam", "Viet Nam"],
  RU: ["Russian Federation"],
  CA: ["Canadian"],
  AU: ["Aussie", "Australian"],
  MA: ["Maroc", "Moroccan"],
  EG: ["Misr", "Egyptian"],
  TH: ["Thai"],
  ID: ["Indonesian"],
  PH: ["Filipino"],
  MY: ["Malaysian"],
  SG: ["Singaporean"],
  TW: ["ROC", "Taiwanese"],
  HK: ["HK"],
};

const ZONE_ALIASES: Readonly<Record<string, readonly string[]>> = {
  UTC: ["Coordinated Universal Time", "GMT", "Greenwich", "Zulu", "Universal"],
  "Europe/Warsaw": [
    "Warszawa",
    "Kraków",
    "Krakow",
    "Gdańsk",
    "Gdansk",
    "Wrocław",
    "Wroclaw",
    "Poznań",
    "Poznan",
    "Łódź",
    "Lodz",
    "Katowice",
    "Szczecin",
    "Lublin",
    "CET",
    "CEST",
  ],
  "Europe/Lisbon": ["Lisboa", "Porto", "Faro", "Algarve", "Coimbra", "WET", "WEST"],
  "Atlantic/Madeira": ["Funchal"],
  "Atlantic/Azores": ["Ponta Delgada", "São Miguel"],
  "Europe/London": ["Manchester", "Edinburgh", "Glasgow", "Birmingham", "Liverpool", "Belfast", "Cardiff", "GMT", "BST"],
  "Europe/Dublin": ["Cork", "Galway", "Limerick", "IST"],
  "Europe/Paris": ["Lyon", "Marseille", "Nice", "Bordeaux", "Toulouse", "Strasbourg", "Lille", "CET", "CEST"],
  "Europe/Berlin": ["Munich", "München", "Frankfurt", "Hamburg", "Cologne", "Köln", "Stuttgart", "Düsseldorf", "Dusseldorf", "Nuremberg", "CET", "CEST"],
  "Europe/Madrid": ["Barcelona", "Seville", "Sevilla", "Valencia", "Málaga", "Malaga", "Bilbao", "Mallorca", "Palma", "Ibiza", "Granada", "CET", "CEST"],
  "Atlantic/Canary": ["Tenerife", "Gran Canaria", "Lanzarote", "Fuerteventura", "Las Palmas"],
  "Europe/Rome": ["Roma", "Milan", "Milano", "Venice", "Venezia", "Florence", "Firenze", "Naples", "Napoli", "Turin", "Bologna", "Palermo", "Sicily", "CET", "CEST"],
  "Europe/Amsterdam": ["Rotterdam", "The Hague", "Den Haag", "Utrecht", "Eindhoven", "Schiphol", "CET", "CEST"],
  "Europe/Brussels": ["Bruxelles", "Brussel", "Antwerp", "Ghent", "Bruges", "CET", "CEST"],
  "Europe/Zurich": ["Zuerich", "Geneva", "Genève", "Basel", "Bern", "Lucerne", "Lausanne", "CET", "CEST"],
  "Europe/Vienna": ["Wien", "Salzburg", "Innsbruck", "Graz", "CET", "CEST"],
  "Europe/Prague": ["Praha", "Brno", "Ostrava", "CET", "CEST"],
  "Europe/Budapest": ["Debrecen", "CET", "CEST"],
  "Europe/Stockholm": ["Gothenburg", "Göteborg", "Malmö", "Malmo", "CET", "CEST"],
  "Europe/Oslo": ["Bergen", "Trondheim", "Tromsø", "Tromso", "Stavanger", "CET", "CEST"],
  "Europe/Copenhagen": ["København", "Kobenhavn", "Aarhus", "Odense", "CET", "CEST"],
  "Europe/Helsinki": ["Tampere", "Turku", "Rovaniemi", "EET", "EEST"],
  "Europe/Athens": ["Thessaloniki", "Santorini", "Crete", "Mykonos", "Rhodes", "EET", "EEST"],
  "Europe/Bucharest": ["București", "Bucuresti", "Cluj", "Timisoara", "EET", "EEST"],
  "Europe/Zagreb": ["Split", "Dubrovnik", "Zadar"],
  "Europe/Kyiv": ["Kiev", "Lviv", "Odesa", "Odessa", "Kharkiv", "Dnipro", "EET", "EEST"],
  "Europe/Istanbul": ["Ankara", "Antalya", "Izmir", "İzmir", "Cappadocia", "TRT"],
  "Europe/Moscow": ["Moskva", "Saint Petersburg", "St Petersburg", "MSK"],
  "America/New_York": [
    "NYC",
    "New York City",
    "Manhattan",
    "Brooklyn",
    "Boston",
    "Miami",
    "Washington",
    "Washington DC",
    "Philadelphia",
    "Atlanta",
    "Orlando",
    "Charlotte",
    "Pittsburgh",
    "EST",
    "EDT",
    "ET",
  ],
  "America/Chicago": [
    "Dallas",
    "Houston",
    "Austin",
    "San Antonio",
    "Minneapolis",
    "New Orleans",
    "Nashville",
    "Kansas City",
    "St Louis",
    "Milwaukee",
    "CST",
    "CDT",
    "CT",
  ],
  "America/Denver": ["Salt Lake City", "Albuquerque", "Boulder", "Colorado Springs", "MST", "MDT", "MT"],
  "America/Phoenix": ["Arizona", "Tucson", "Scottsdale", "Mesa", "MST"],
  "America/Los_Angeles": [
    "LA",
    "San Francisco",
    "SF",
    "Seattle",
    "San Diego",
    "Las Vegas",
    "Portland",
    "San Jose",
    "Sacramento",
    "PST",
    "PDT",
    "PT",
  ],
  "America/Anchorage": ["Alaska", "Fairbanks", "AKST", "AKDT"],
  "Pacific/Honolulu": ["Hawaii", "Oahu", "Maui", "Kauai", "HST"],
  "America/Toronto": ["Montreal", "Montréal", "Ottawa", "Quebec", "Québec", "Hamilton", "EST", "EDT"],
  "America/Vancouver": ["Victoria", "Whistler", "Kelowna", "PST", "PDT"],
  "America/Edmonton": ["Calgary", "Banff", "Jasper", "MST", "MDT"],
  "America/Halifax": ["Nova Scotia", "AST", "ADT"],
  "America/Mexico_City": ["CDMX", "Ciudad de México", "Guadalajara", "Oaxaca", "Puebla"],
  "America/Cancun": ["Playa del Carmen", "Tulum", "Cozumel"],
  "America/Sao_Paulo": ["Rio de Janeiro", "Rio", "Brasília", "Brasilia", "Belo Horizonte", "Curitiba", "Porto Alegre", "Florianópolis", "BRT"],
  "America/Argentina/Buenos_Aires": ["Mendoza", "Bariloche", "Patagonia", "Rosario", "ART"],
  "America/Santiago": ["Valparaíso", "Valparaiso", "Atacama", "CLT"],
  "America/Bogota": ["Medellín", "Medellin", "Cartagena", "Cali", "COT"],
  "America/Lima": ["Cusco", "Cuzco", "Machu Picchu", "Arequipa", "PET"],
  "America/Costa_Rica": ["San José", "San Jose"],
  "Asia/Tokyo": ["Kyoto", "Osaka", "Sapporo", "Fukuoka", "Nagoya", "Okinawa", "Yokohama", "Hiroshima", "Narita", "Haneda", "JST"],
  "Asia/Seoul": ["Busan", "Incheon", "Jeju", "Daegu", "KST"],
  "Asia/Shanghai": ["Beijing", "Shenzhen", "Guangzhou", "Chengdu", "Hangzhou", "Xi'an", "Xian", "Nanjing", "CST"],
  "Asia/Hong_Kong": ["Kowloon", "HKT"],
  "Asia/Taipei": ["Kaohsiung", "Taichung", "Tainan"],
  "Asia/Singapore": ["Changi", "SGT"],
  "Asia/Bangkok": ["Phuket", "Chiang Mai", "Krabi", "Pattaya", "ICT"],
  "Asia/Ho_Chi_Minh": ["Saigon", "Hanoi", "Hà Nội", "Da Nang", "Đà Nẵng", "Hội An"],
  "Asia/Jakarta": ["Yogyakarta", "Bandung", "Surabaya", "WIB"],
  "Asia/Makassar": ["Bali", "Denpasar", "Ubud", "Lombok", "WITA"],
  "Asia/Manila": ["Cebu", "Boracay", "Davao", "PHT"],
  "Asia/Kuala_Lumpur": ["KL", "Penang", "Langkawi", "Johor Bahru", "MYT"],
  "Asia/Kolkata": ["Calcutta", "Mumbai", "Bombay", "Delhi", "New Delhi", "Bengaluru", "Bangalore", "Chennai", "Madras", "Hyderabad", "Pune", "Goa", "Jaipur", "IST"],
  "Asia/Dubai": ["Abu Dhabi", "Sharjah", "GST"],
  "Asia/Qatar": ["Doha"],
  "Asia/Riyadh": ["Jeddah", "Mecca", "Medina"],
  "Asia/Jerusalem": ["Tel Aviv", "Haifa", "Eilat"],
  "Australia/Sydney": ["Canberra", "Newcastle", "AEST", "AEDT"],
  "Australia/Melbourne": ["Geelong", "AEST", "AEDT"],
  "Australia/Brisbane": ["Gold Coast", "Cairns", "Sunshine Coast", "AEST"],
  "Australia/Perth": ["Fremantle", "AWST"],
  "Australia/Adelaide": ["ACST", "ACDT"],
  "Pacific/Auckland": ["Wellington", "Christchurch", "Queenstown", "NZST", "NZDT"],
  "Africa/Johannesburg": ["Cape Town", "Durban", "Pretoria", "SAST"],
  "Africa/Casablanca": ["Marrakech", "Marrakesh", "Rabat", "Fes", "Tangier"],
  "Africa/Cairo": ["Alexandria", "Luxor", "Giza", "Sharm El Sheikh"],
  "Africa/Nairobi": ["Mombasa", "EAT"],
};

/** Primary hubs that should lead within multi-zone countries (e.g. New York before Anchorage). */
const PRIMARY_COUNTRY_HUBS = new Set<string>([
  "America/New_York",
  "America/Los_Angeles",
  "America/Chicago",
  "America/Toronto",
  "America/Vancouver",
  "America/Mexico_City",
  "America/Sao_Paulo",
  "America/Argentina/Buenos_Aires",
  "Europe/Lisbon",
  "Europe/Madrid",
  "Europe/Berlin",
  "Europe/Kyiv",
  "Europe/Moscow",
  "Asia/Shanghai",
  "Asia/Jakarta",
  "Australia/Sydney",
  "Australia/Melbourne",
  "Pacific/Auckland",
  "Pacific/Tahiti",
]);

/** High-priority global travel hubs and primary country zones. */
const HIGH_PRIORITY_ZONES = new Set<string>([
  "UTC",
  "Europe/London",
  "Europe/Lisbon",
  "Europe/Madrid",
  "Europe/Paris",
  "Europe/Berlin",
  "Europe/Warsaw",
  "Europe/Rome",
  "Europe/Amsterdam",
  "Europe/Brussels",
  "Europe/Zurich",
  "Europe/Vienna",
  "Europe/Prague",
  "Europe/Budapest",
  "Europe/Stockholm",
  "Europe/Oslo",
  "Europe/Copenhagen",
  "Europe/Helsinki",
  "Europe/Dublin",
  "Europe/Athens",
  "Europe/Istanbul",
  "Europe/Kyiv",
  "Europe/Moscow",
  "America/New_York",
  "America/Chicago",
  "America/Denver",
  "America/Los_Angeles",
  "America/Phoenix",
  "America/Anchorage",
  "Pacific/Honolulu",
  "America/Toronto",
  "America/Vancouver",
  "America/Edmonton",
  "America/Mexico_City",
  "America/Cancun",
  "America/Sao_Paulo",
  "America/Argentina/Buenos_Aires",
  "America/Santiago",
  "America/Bogota",
  "America/Lima",
  "Asia/Tokyo",
  "Asia/Seoul",
  "Asia/Shanghai",
  "Asia/Hong_Kong",
  "Asia/Taipei",
  "Asia/Singapore",
  "Asia/Bangkok",
  "Asia/Ho_Chi_Minh",
  "Asia/Jakarta",
  "Asia/Makassar",
  "Asia/Manila",
  "Asia/Kuala_Lumpur",
  "Asia/Kolkata",
  "Asia/Dubai",
  "Asia/Qatar",
  "Asia/Jerusalem",
  "Australia/Sydney",
  "Australia/Melbourne",
  "Australia/Brisbane",
  "Australia/Perth",
  "Australia/Adelaide",
  "Pacific/Auckland",
  "Africa/Johannesburg",
  "Africa/Casablanca",
  "Africa/Cairo",
  "Africa/Nairobi",
  "Atlantic/Reykjavik",
  "Atlantic/Canary",
  "Atlantic/Azores",
  "Atlantic/Madeira",
]);

/** Curated browsing order when the search input is empty. */
export const POPULAR_TIME_ZONE_IDS: readonly string[] = [
  "Europe/London",
  "Europe/Lisbon",
  "Europe/Paris",
  "Europe/Berlin",
  "Europe/Warsaw",
  "Europe/Madrid",
  "Europe/Rome",
  "Europe/Amsterdam",
  "Europe/Zurich",
  "Europe/Athens",
  "Europe/Istanbul",
  "America/New_York",
  "America/Chicago",
  "America/Denver",
  "America/Los_Angeles",
  "America/Toronto",
  "America/Vancouver",
  "America/Mexico_City",
  "America/Sao_Paulo",
  "America/Argentina/Buenos_Aires",
  "Asia/Dubai",
  "Asia/Kolkata",
  "Asia/Bangkok",
  "Asia/Singapore",
  "Asia/Hong_Kong",
  "Asia/Shanghai",
  "Asia/Seoul",
  "Asia/Tokyo",
  "Australia/Sydney",
  "Pacific/Auckland",
  "Africa/Johannesburg",
  "UTC",
];

function extractCityFromIana(ianaId: string): string {
  if (CITY_DISPLAY_OVERRIDES[ianaId]) {
    return CITY_DISPLAY_OVERRIDES[ianaId]!;
  }
  const parts = ianaId.split("/");
  const leaf = parts[parts.length - 1] ?? ianaId;
  return leaf.replace(/_/g, " ");
}

function cleanRegionDetail(ianaId: string, rawDetail?: string): string {
  if (REGION_DETAIL_OVERRIDES[ianaId]) {
    return REGION_DETAIL_OVERRIDES[ianaId]!;
  }
  if (!rawDetail) return "";
  return rawDetail.trim();
}

function buildEntry(
  id: string,
  countryCode: string,
  rawDetail: string | undefined,
  singleZoneCountry: boolean,
): TimeZoneEntry {
  const city = extractCityFromIana(id);
  const country = countryCode ? (ISO_COUNTRIES[countryCode] ?? countryCode) : "";
  const label = country && normalizeSearchText(country) !== normalizeSearchText(city)
    ? `${city}, ${country}`
    : city;
  const regionDetail = cleanRegionDetail(id, rawDetail);

  const aliasList: string[] = [];
  if (countryCode && COUNTRY_ALIASES[countryCode]) {
    aliasList.push(...COUNTRY_ALIASES[countryCode]!);
  }
  if (ZONE_ALIASES[id]) {
    aliasList.push(...ZONE_ALIASES[id]!);
  }

  let priority = 0;
  if (PRIMARY_COUNTRY_HUBS.has(id)) {
    priority = 4;
  } else if (HIGH_PRIORITY_ZONES.has(id)) {
    priority = 3;
  } else if (singleZoneCountry) {
    priority = 2;
  } else if (REGION_DETAIL_OVERRIDES[id]) {
    priority = 2;
  } else if (!id.includes("/Indiana/") && !id.includes("/Kentucky/") && !id.includes("/North_Dakota/")) {
    priority = 1;
  }

  const normId = normalizeSearchText(id);
  const idParts = id.split("/");
  const normIdCity = normalizeSearchText(idParts[idParts.length - 1] ?? id);
  const normCity = normalizeSearchText(city);
  const normCountry = normalizeSearchText(country);
  const normCountryCode = countryCode.toLowerCase();
  const normRegion = normalizeSearchText(regionDetail);
  const normAliases = aliasList.map(normalizeSearchText).filter(Boolean);

  return {
    id,
    city,
    country,
    countryCode,
    label,
    regionDetail,
    aliases: aliasList,
    priority,
    normId,
    normIdCity,
    normCity,
    normCountry,
    normCountryCode,
    normRegion,
    normAliases,
    normCityWords: splitWords(normCity),
    normCountryWords: splitWords(normCountry),
    normAliasWords: normAliases.flatMap(splitWords),
    normRegionWords: splitWords(normRegion),
  };
}

let cachedCatalog: TimeZoneEntry[] | null = null;
let cachedById: Map<string, TimeZoneEntry> | null = null;
let cachedLowerToCanonical: Map<string, string> | null = null;

function ensureCatalog(): {
  catalog: TimeZoneEntry[];
  byId: Map<string, TimeZoneEntry>;
  lowerToCanonical: Map<string, string>;
} {
  if (cachedCatalog && cachedById && cachedLowerToCanonical) {
    return {
      catalog: cachedCatalog,
      byId: cachedById,
      lowerToCanonical: cachedLowerToCanonical,
    };
  }

  const countryZoneCount = new Map<string, number>();
  for (const [, cc] of RAW_TIME_ZONES) {
    countryZoneCount.set(cc, (countryZoneCount.get(cc) ?? 0) + 1);
  }

  const catalog: TimeZoneEntry[] = [];
  const byId = new Map<string, TimeZoneEntry>();
  const lowerToCanonical = new Map<string, string>();

  const register = (entry: TimeZoneEntry) => {
    catalog.push(entry);
    byId.set(entry.id, entry);
    lowerToCanonical.set(entry.id.toLowerCase(), entry.id);
  };

  for (const [id, cc, detail] of RAW_TIME_ZONES) {
    const singleZoneCountry = (countryZoneCount.get(cc) ?? 0) === 1;
    register(buildEntry(id, cc, detail, singleZoneCountry));
  }

  register(buildEntry("UTC", "", "Coordinated Universal Time", true));

  // Allow typing any extra runtime-supported IANA alias without duplicating legacy entries in search.
  for (const zoneId of getAvailableTimeZones()) {
    if (lowerToCanonical.has(zoneId.toLowerCase())) continue;
    lowerToCanonical.set(zoneId.toLowerCase(), zoneId);
  }

  cachedCatalog = catalog;
  cachedById = byId;
  cachedLowerToCanonical = lowerToCanonical;

  return { catalog, byId, lowerToCanonical };
}

export function getTimeZoneCatalog(): readonly TimeZoneEntry[] {
  return ensureCatalog().catalog;
}

export function getTimeZoneEntry(ianaId: string): TimeZoneEntry | null {
  const canonical = resolveCanonicalTimeZone(ianaId);
  if (!canonical) return null;
  const { byId } = ensureCatalog();
  const existing = byId.get(canonical);
  if (existing) return existing;
  return buildEntry(canonical, "", undefined, false);
}

/**
 * Resolves an exact IANA time zone identifier (case-insensitive) to its canonical form.
 * Returns null if the input is not a valid IANA time zone.
 */
export function resolveCanonicalTimeZone(input: string): string | null {
  const trimmed = input.trim();
  if (!trimmed) return null;

  const { lowerToCanonical } = ensureCatalog();
  const exact = lowerToCanonical.get(trimmed.toLowerCase());
  if (exact && isValidIanaTimeZone(exact)) {
    return exact;
  }

  if (isValidIanaTimeZone(trimmed)) {
    return trimmed;
  }

  return null;
}

const offsetCache = new Map<string, TimeZoneOffsetInfo>();

function getReferenceInstant(referenceDate?: string | null): { date: Date; key: string } {
  if (referenceDate) {
    const parts = parseIsoDateParts(referenceDate);
    if (parts) {
      return {
        date: new Date(Date.UTC(parts.year, parts.month - 1, parts.day, 12, 0, 0)),
        key: `${parts.year}-${String(parts.month).padStart(2, "0")}-${String(parts.day).padStart(2, "0")}`,
      };
    }
  }
  const now = new Date();
  const y = now.getUTCFullYear();
  const m = now.getUTCMonth();
  const d = now.getUTCDate();
  return {
    date: new Date(Date.UTC(y, m, d, 12, 0, 0)),
    key: `${y}-${String(m + 1).padStart(2, "0")}-${String(d).padStart(2, "0")}`,
  };
}

export function formatUtcOffset(offsetMinutes: number): string {
  if (offsetMinutes === 0) return "UTC+0";
  const sign = offsetMinutes > 0 ? "+" : "-";
  const abs = Math.abs(offsetMinutes);
  const hours = Math.floor(abs / 60);
  const minutes = abs % 60;
  return minutes === 0
    ? `UTC${sign}${hours}`
    : `UTC${sign}${hours}:${String(minutes).padStart(2, "0")}`;
}

export function getTimeZoneOffsetInfo(
  timeZone: string,
  referenceDate?: string | null,
): TimeZoneOffsetInfo {
  const { date, key } = getReferenceInstant(referenceDate);
  const cacheKey = `${timeZone}|${key}`;
  const cached = offsetCache.get(cacheKey);
  if (cached) return cached;

  try {
    const parts = new Intl.DateTimeFormat("en-US", {
      timeZone,
      year: "numeric",
      month: "2-digit",
      day: "2-digit",
      hour: "2-digit",
      minute: "2-digit",
      second: "2-digit",
      hourCycle: "h23",
    }).formatToParts(date);

    const readPart = (type: Intl.DateTimeFormatPartTypes) =>
      Number(parts.find((p) => p.type === type)?.value ?? "0");

    const asUtcMs = Date.UTC(
      readPart("year"),
      readPart("month") - 1,
      readPart("day"),
      readPart("hour") % 24,
      readPart("minute"),
      readPart("second"),
    );

    const offsetMinutes = Math.round((asUtcMs - date.getTime()) / 60_000);
    const info: TimeZoneOffsetInfo = {
      offsetMinutes,
      offsetLabel: formatUtcOffset(offsetMinutes),
    };
    if (offsetCache.size > 4000) {
      offsetCache.clear();
    }
    offsetCache.set(cacheKey, info);
    return info;
  } catch {
    return { offsetMinutes: 0, offsetLabel: "UTC" };
  }
}

export function formatTimeZoneFriendly(ianaId: string): string {
  const entry = getTimeZoneEntry(ianaId);
  return entry ? entry.label : ianaId;
}

function parseOffsetQuery(rawQuery: string): string | null {
  const compact = rawQuery.trim().toLowerCase().replace(/\s+/g, "");
  const match = /^(?:utc|gmt)?([+-])(\d{1,2})(?::?(\d{2}))?$/.exec(compact);
  if (!match) return null;
  const sign = match[1]!;
  const hours = Number(match[2]);
  const minutes = match[3] ? Number(match[3]) : 0;
  if (hours > 14 || minutes > 59) return null;
  if (hours === 0 && minutes === 0) return "UTC+0";
  return minutes === 0
    ? `UTC${sign}${hours}`
    : `UTC${sign}${hours}:${String(minutes).padStart(2, "0")}`;
}

function scoreSingleToken(
  entry: TimeZoneEntry,
  token: string,
  offsetLabelLower: string,
  parsedOffsetLower: string | null,
): number {
  if (!token) return 0;

  if (entry.normId === token) return 1000;
  if (entry.normCity === token) return 950;
  if (entry.normCountry === token) return 900;
  if (entry.normAliases.some((a) => a === token)) return 860;
  if (token.length === 2 && entry.normCountryCode === token) return 820;

  if (entry.normCity.startsWith(token)) return 800;
  if (entry.normCountry.startsWith(token)) return 780;
  if (entry.normAliases.some((a) => a.startsWith(token))) return 740;
  if (entry.normCityWords.some((w) => w.startsWith(token))) return 720;
  if (entry.normCountryWords.some((w) => w.startsWith(token))) return 700;
  if (entry.normAliasWords.some((w) => w.startsWith(token))) return 660;
  if (entry.normId.startsWith(token)) return 640;
  if (entry.normIdCity.startsWith(token)) return 630;
  if (entry.normRegionWords.some((w) => w.startsWith(token))) return 600;

  if (parsedOffsetLower && offsetLabelLower === parsedOffsetLower) return 620;
  if (offsetLabelLower.startsWith(token)) return 560;

  // Substring matches are ranked far below city/country/alias prefix matches.
  if (entry.normCity.includes(token)) return 300;
  if (entry.normCountry.includes(token)) return 280;
  if (entry.normAliases.some((a) => a.includes(token))) return 250;
  if (entry.normRegion.includes(token)) return 220;
  if (entry.normId.includes(token)) return 200;

  return 0;
}

export interface SearchTimeZonesOptions {
  referenceDate?: string | null;
  selectedId?: string | null;
  browserZoneId?: string | null;
  limit?: number;
}

export function searchTimeZones(
  query: string,
  options?: SearchTimeZonesOptions,
): TimeZoneSearchResult[] {
  const { catalog, byId } = ensureCatalog();
  const limit = options?.limit ?? 60;
  const referenceDate = options?.referenceDate ?? null;
  const trimmed = query.trim();

  if (!trimmed) {
    const ordered: TimeZoneEntry[] = [];
    const seen = new Set<string>();
    const addById = (id?: string | null) => {
      if (!id) return;
      const canonical = resolveCanonicalTimeZone(id);
      if (!canonical || seen.has(canonical)) return;
      const entry = byId.get(canonical) ?? getTimeZoneEntry(canonical);
      if (!entry) return;
      seen.add(canonical);
      ordered.push(entry);
    };

    addById(options?.selectedId);
    addById(options?.browserZoneId);
    for (const popularId of POPULAR_TIME_ZONE_IDS) {
      addById(popularId);
    }
    for (const entry of catalog) {
      if (ordered.length >= limit) break;
      if (!seen.has(entry.id)) {
        seen.add(entry.id);
        ordered.push(entry);
      }
    }

    return ordered.slice(0, limit).map((entry) => {
      const offset = getTimeZoneOffsetInfo(entry.id, referenceDate);
      return {
        entry,
        offsetMinutes: offset.offsetMinutes,
        offsetLabel: offset.offsetLabel,
        score: 0,
      };
    });
  }

  const normalizedQuery = normalizeSearchText(trimmed);
  const rawLower = trimmed.toLowerCase();
  const parsedOffset = parseOffsetQuery(trimmed);
  const parsedOffsetLower = parsedOffset ? parsedOffset.toLowerCase() : null;
  const tokens = normalizedQuery.split(" ").filter(Boolean);

  if (tokens.length === 0 && !parsedOffsetLower) {
    return [];
  }

  const results: TimeZoneSearchResult[] = [];

  for (const entry of catalog) {
    const offset = getTimeZoneOffsetInfo(entry.id, referenceDate);
    const offsetLower = offset.offsetLabel.toLowerCase();

    // Direct full-query match first (gives strongest boost to exact multi-word names like "new york" or "europe/warsaw")
    let score = 0;
    if (entry.id.toLowerCase() === rawLower) {
      score = 1200;
    } else if (entry.normCity === normalizedQuery) {
      score = 1100;
    } else if (entry.normCountry === normalizedQuery) {
      score = 1050;
    } else if (entry.normAliases.some((a) => a === normalizedQuery)) {
      score = 1000;
    } else if (parsedOffsetLower && offsetLower === parsedOffsetLower) {
      score = 720;
    } else if (tokens.length === 1) {
      score = scoreSingleToken(entry, tokens[0]!, offsetLower, parsedOffsetLower);
    } else {
      // Multi-token query: every token must match somewhere
      let total = 0;
      let allMatched = true;
      for (const token of tokens) {
        const tokenScore = scoreSingleToken(
          entry,
          token,
          offsetLower,
          parseOffsetQuery(token)?.toLowerCase() ?? null,
        );
        if (tokenScore === 0) {
          allMatched = false;
          break;
        }
        total += tokenScore;
      }
      if (allMatched) {
        score = Math.round(total / tokens.length) + 40;
      }
    }

    if (score > 0) {
      // Priority tie-breaker ensures primary zones beat obscure regional sub-zones
      score += entry.priority * 18;
      if (options?.selectedId && entry.id === options.selectedId) {
        score += 4;
      }
      results.push({
        entry,
        offsetMinutes: offset.offsetMinutes,
        offsetLabel: offset.offsetLabel,
        score,
      });
    }
  }

  results.sort((a, b) => {
    if (b.score !== a.score) return b.score - a.score;
    if (b.entry.priority !== a.entry.priority) return b.entry.priority - a.entry.priority;
    return a.entry.label.localeCompare(b.entry.label);
  });

  return results.slice(0, limit);
}
