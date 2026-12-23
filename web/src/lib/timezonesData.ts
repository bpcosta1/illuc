// Local time zone and country catalog derived from the IANA Time Zone Database
// (zone.tab and iso3166.tab), which is in the public domain.
// No external API calls are ever made.

export type RawTimeZoneTuple = readonly [ianaId: string, countryCode: string, detail?: string];

export const ISO_COUNTRIES: Readonly<Record<string, string>> = {
  "AD": "Andorra",
  "AE": "United Arab Emirates",
  "AF": "Afghanistan",
  "AG": "Antigua & Barbuda",
  "AI": "Anguilla",
  "AL": "Albania",
  "AM": "Armenia",
  "AO": "Angola",
  "AQ": "Antarctica",
  "AR": "Argentina",
  "AS": "American Samoa",
  "AT": "Austria",
  "AU": "Australia",
  "AW": "Aruba",
  "AX": "Åland Islands",
  "AZ": "Azerbaijan",
  "BA": "Bosnia & Herzegovina",
  "BB": "Barbados",
  "BD": "Bangladesh",
  "BE": "Belgium",
  "BF": "Burkina Faso",
  "BG": "Bulgaria",
  "BH": "Bahrain",
  "BI": "Burundi",
  "BJ": "Benin",
  "BL": "Saint Barthelemy",
  "BM": "Bermuda",
  "BN": "Brunei",
  "BO": "Bolivia",
  "BQ": "Caribbean Netherlands",
  "BR": "Brazil",
  "BS": "Bahamas",
  "BT": "Bhutan",
  "BV": "Bouvet Island",
  "BW": "Botswana",
  "BY": "Belarus",
  "BZ": "Belize",
  "CA": "Canada",
  "CC": "Cocos (Keeling) Islands",
  "CD": "DR Congo",
  "CF": "Central African Rep.",
  "CG": "Republic of the Congo",
  "CH": "Switzerland",
  "CI": "Ivory Coast",
  "CK": "Cook Islands",
  "CL": "Chile",
  "CM": "Cameroon",
  "CN": "China",
  "CO": "Colombia",
  "CR": "Costa Rica",
  "CU": "Cuba",
  "CV": "Cape Verde",
  "CW": "Curaçao",
  "CX": "Christmas Island",
  "CY": "Cyprus",
  "CZ": "Czech Republic",
  "DE": "Germany",
  "DJ": "Djibouti",
  "DK": "Denmark",
  "DM": "Dominica",
  "DO": "Dominican Republic",
  "DZ": "Algeria",
  "EC": "Ecuador",
  "EE": "Estonia",
  "EG": "Egypt",
  "EH": "Western Sahara",
  "ER": "Eritrea",
  "ES": "Spain",
  "ET": "Ethiopia",
  "FI": "Finland",
  "FJ": "Fiji",
  "FK": "Falkland Islands",
  "FM": "Micronesia",
  "FO": "Faroe Islands",
  "FR": "France",
  "GA": "Gabon",
  "GB": "United Kingdom",
  "GD": "Grenada",
  "GE": "Georgia",
  "GF": "French Guiana",
  "GG": "Guernsey",
  "GH": "Ghana",
  "GI": "Gibraltar",
  "GL": "Greenland",
  "GM": "Gambia",
  "GN": "Guinea",
  "GP": "Guadeloupe",
  "GQ": "Equatorial Guinea",
  "GR": "Greece",
  "GS": "South Georgia & the South Sandwich Islands",
  "GT": "Guatemala",
  "GU": "Guam",
  "GW": "Guinea-Bissau",
  "GY": "Guyana",
  "HK": "Hong Kong",
  "HM": "Heard Island & McDonald Islands",
  "HN": "Honduras",
  "HR": "Croatia",
  "HT": "Haiti",
  "HU": "Hungary",
  "ID": "Indonesia",
  "IE": "Ireland",
  "IL": "Israel",
  "IM": "Isle of Man",
  "IN": "India",
  "IO": "British Indian Ocean Territory",
  "IQ": "Iraq",
  "IR": "Iran",
  "IS": "Iceland",
  "IT": "Italy",
  "JE": "Jersey",
  "JM": "Jamaica",
  "JO": "Jordan",
  "JP": "Japan",
  "KE": "Kenya",
  "KG": "Kyrgyzstan",
  "KH": "Cambodia",
  "KI": "Kiribati",
  "KM": "Comoros",
  "KN": "Saint Kitts & Nevis",
  "KP": "North Korea",
  "KR": "South Korea",
  "KW": "Kuwait",
  "KY": "Cayman Islands",
  "KZ": "Kazakhstan",
  "LA": "Laos",
  "LB": "Lebanon",
  "LC": "Saint Lucia",
  "LI": "Liechtenstein",
  "LK": "Sri Lanka",
  "LR": "Liberia",
  "LS": "Lesotho",
  "LT": "Lithuania",
  "LU": "Luxembourg",
  "LV": "Latvia",
  "LY": "Libya",
  "MA": "Morocco",
  "MC": "Monaco",
  "MD": "Moldova",
  "ME": "Montenegro",
  "MF": "Saint Martin",
  "MG": "Madagascar",
  "MH": "Marshall Islands",
  "MK": "North Macedonia",
  "ML": "Mali",
  "MM": "Myanmar (Burma)",
  "MN": "Mongolia",
  "MO": "Macau",
  "MP": "Northern Mariana Islands",
  "MQ": "Martinique",
  "MR": "Mauritania",
  "MS": "Montserrat",
  "MT": "Malta",
  "MU": "Mauritius",
  "MV": "Maldives",
  "MW": "Malawi",
  "MX": "Mexico",
  "MY": "Malaysia",
  "MZ": "Mozambique",
  "NA": "Namibia",
  "NC": "New Caledonia",
  "NE": "Niger",
  "NF": "Norfolk Island",
  "NG": "Nigeria",
  "NI": "Nicaragua",
  "NL": "Netherlands",
  "NO": "Norway",
  "NP": "Nepal",
  "NR": "Nauru",
  "NU": "Niue",
  "NZ": "New Zealand",
  "OM": "Oman",
  "PA": "Panama",
  "PE": "Peru",
  "PF": "French Polynesia",
  "PG": "Papua New Guinea",
  "PH": "Philippines",
  "PK": "Pakistan",
  "PL": "Poland",
  "PM": "Saint Pierre & Miquelon",
  "PN": "Pitcairn",
  "PR": "Puerto Rico",
  "PS": "Palestine",
  "PT": "Portugal",
  "PW": "Palau",
  "PY": "Paraguay",
  "QA": "Qatar",
  "RE": "Réunion",
  "RO": "Romania",
  "RS": "Serbia",
  "RU": "Russia",
  "RW": "Rwanda",
  "SA": "Saudi Arabia",
  "SB": "Solomon Islands",
  "SC": "Seychelles",
  "SD": "Sudan",
  "SE": "Sweden",
  "SG": "Singapore",
  "SH": "Saint Helena",
  "SI": "Slovenia",
  "SJ": "Svalbard & Jan Mayen",
  "SK": "Slovakia",
  "SL": "Sierra Leone",
  "SM": "San Marino",
  "SN": "Senegal",
  "SO": "Somalia",
  "SR": "Suriname",
  "SS": "South Sudan",
  "ST": "Sao Tome & Principe",
  "SV": "El Salvador",
  "SX": "Sint Maarten",
  "SY": "Syria",
  "SZ": "Eswatini (Swaziland)",
  "TC": "Turks & Caicos Is",
  "TD": "Chad",
  "TF": "French S. Terr.",
  "TG": "Togo",
  "TH": "Thailand",
  "TJ": "Tajikistan",
  "TK": "Tokelau",
  "TL": "East Timor",
  "TM": "Turkmenistan",
  "TN": "Tunisia",
  "TO": "Tonga",
  "TR": "Turkey",
  "TT": "Trinidad & Tobago",
  "TV": "Tuvalu",
  "TW": "Taiwan",
  "TZ": "Tanzania",
  "UA": "Ukraine",
  "UG": "Uganda",
  "UM": "US minor outlying islands",
  "US": "United States",
  "UY": "Uruguay",
  "UZ": "Uzbekistan",
  "VA": "Vatican City",
  "VC": "Saint Vincent & the Grenadines",
  "VE": "Venezuela",
  "VG": "British Virgin Islands",
  "VI": "U.S. Virgin Islands",
  "VN": "Vietnam",
  "VU": "Vanuatu",
  "WF": "Wallis & Futuna",
  "WS": "Samoa",
  "YE": "Yemen",
  "YT": "Mayotte",
  "ZA": "South Africa",
  "ZM": "Zambia",
  "ZW": "Zimbabwe"
};

export const RAW_TIME_ZONES: readonly RawTimeZoneTuple[] = [
  [
    "Europe/Andorra",
    "AD"
  ],
  [
    "Asia/Dubai",
    "AE"
  ],
  [
    "Asia/Kabul",
    "AF"
  ],
  [
    "America/Antigua",
    "AG"
  ],
  [
    "America/Anguilla",
    "AI"
  ],
  [
    "Europe/Tirane",
    "AL"
  ],
  [
    "Asia/Yerevan",
    "AM"
  ],
  [
    "Africa/Luanda",
    "AO"
  ],
  [
    "Antarctica/McMurdo",
    "AQ",
    "New Zealand time - McMurdo, South Pole"
  ],
  [
    "Antarctica/Casey",
    "AQ",
    "Casey"
  ],
  [
    "Antarctica/Davis",
    "AQ",
    "Davis"
  ],
  [
    "Antarctica/DumontDUrville",
    "AQ",
    "Dumont-d'Urville"
  ],
  [
    "Antarctica/Mawson",
    "AQ",
    "Mawson"
  ],
  [
    "Antarctica/Palmer",
    "AQ",
    "Palmer"
  ],
  [
    "Antarctica/Rothera",
    "AQ",
    "Rothera"
  ],
  [
    "Antarctica/Syowa",
    "AQ",
    "Syowa"
  ],
  [
    "Antarctica/Troll",
    "AQ",
    "Troll"
  ],
  [
    "Antarctica/Vostok",
    "AQ",
    "Vostok"
  ],
  [
    "America/Argentina/Buenos_Aires",
    "AR",
    "Buenos Aires (BA, CF)"
  ],
  [
    "America/Argentina/Cordoba",
    "AR",
    "Argentina (most areas: CB, CC, CN, ER, FM, MN, SE, SF)"
  ],
  [
    "America/Argentina/Salta",
    "AR",
    "Salta (SA, LP, NQ, RN)"
  ],
  [
    "America/Argentina/Jujuy",
    "AR",
    "Jujuy (JY)"
  ],
  [
    "America/Argentina/Tucuman",
    "AR",
    "Tucuman (TM)"
  ],
  [
    "America/Argentina/Catamarca",
    "AR",
    "Catamarca (CT), Chubut (CH)"
  ],
  [
    "America/Argentina/La_Rioja",
    "AR",
    "La Rioja (LR)"
  ],
  [
    "America/Argentina/San_Juan",
    "AR",
    "San Juan (SJ)"
  ],
  [
    "America/Argentina/Mendoza",
    "AR",
    "Mendoza (MZ)"
  ],
  [
    "America/Argentina/San_Luis",
    "AR",
    "San Luis (SL)"
  ],
  [
    "America/Argentina/Rio_Gallegos",
    "AR",
    "Santa Cruz (SC)"
  ],
  [
    "America/Argentina/Ushuaia",
    "AR",
    "Tierra del Fuego (TF)"
  ],
  [
    "Pacific/Pago_Pago",
    "AS"
  ],
  [
    "Europe/Vienna",
    "AT"
  ],
  [
    "Australia/Lord_Howe",
    "AU",
    "Lord Howe Island"
  ],
  [
    "Antarctica/Macquarie",
    "AU",
    "Macquarie Island"
  ],
  [
    "Australia/Hobart",
    "AU",
    "Tasmania"
  ],
  [
    "Australia/Melbourne",
    "AU",
    "Victoria"
  ],
  [
    "Australia/Sydney",
    "AU",
    "New South Wales (most areas)"
  ],
  [
    "Australia/Broken_Hill",
    "AU",
    "New South Wales (Yancowinna)"
  ],
  [
    "Australia/Brisbane",
    "AU",
    "Queensland (most areas)"
  ],
  [
    "Australia/Lindeman",
    "AU",
    "Queensland (Whitsunday Islands)"
  ],
  [
    "Australia/Adelaide",
    "AU",
    "South Australia"
  ],
  [
    "Australia/Darwin",
    "AU",
    "Northern Territory"
  ],
  [
    "Australia/Perth",
    "AU",
    "Western Australia (most areas)"
  ],
  [
    "Australia/Eucla",
    "AU",
    "Western Australia (Eucla)"
  ],
  [
    "America/Aruba",
    "AW"
  ],
  [
    "Europe/Mariehamn",
    "AX"
  ],
  [
    "Asia/Baku",
    "AZ"
  ],
  [
    "Europe/Sarajevo",
    "BA"
  ],
  [
    "America/Barbados",
    "BB"
  ],
  [
    "Asia/Dhaka",
    "BD"
  ],
  [
    "Europe/Brussels",
    "BE"
  ],
  [
    "Africa/Ouagadougou",
    "BF"
  ],
  [
    "Europe/Sofia",
    "BG"
  ],
  [
    "Asia/Bahrain",
    "BH"
  ],
  [
    "Africa/Bujumbura",
    "BI"
  ],
  [
    "Africa/Porto-Novo",
    "BJ"
  ],
  [
    "America/St_Barthelemy",
    "BL"
  ],
  [
    "Atlantic/Bermuda",
    "BM"
  ],
  [
    "Asia/Brunei",
    "BN"
  ],
  [
    "America/La_Paz",
    "BO"
  ],
  [
    "America/Kralendijk",
    "BQ"
  ],
  [
    "America/Noronha",
    "BR",
    "Atlantic islands"
  ],
  [
    "America/Belem",
    "BR",
    "Para (east), Amapa"
  ],
  [
    "America/Fortaleza",
    "BR",
    "Brazil (northeast: MA, PI, CE, RN, PB)"
  ],
  [
    "America/Recife",
    "BR",
    "Pernambuco"
  ],
  [
    "America/Araguaina",
    "BR",
    "Tocantins"
  ],
  [
    "America/Maceio",
    "BR",
    "Alagoas, Sergipe"
  ],
  [
    "America/Bahia",
    "BR",
    "Bahia"
  ],
  [
    "America/Sao_Paulo",
    "BR",
    "Brazil (southeast: GO, DF, MG, ES, RJ, SP, PR, SC, RS)"
  ],
  [
    "America/Campo_Grande",
    "BR",
    "Mato Grosso do Sul"
  ],
  [
    "America/Cuiaba",
    "BR",
    "Mato Grosso"
  ],
  [
    "America/Santarem",
    "BR",
    "Para (west)"
  ],
  [
    "America/Porto_Velho",
    "BR",
    "Rondonia"
  ],
  [
    "America/Boa_Vista",
    "BR",
    "Roraima"
  ],
  [
    "America/Manaus",
    "BR",
    "Amazonas (east)"
  ],
  [
    "America/Eirunepe",
    "BR",
    "Amazonas (west)"
  ],
  [
    "America/Rio_Branco",
    "BR",
    "Acre"
  ],
  [
    "America/Nassau",
    "BS"
  ],
  [
    "Asia/Thimphu",
    "BT"
  ],
  [
    "Africa/Gaborone",
    "BW"
  ],
  [
    "Europe/Minsk",
    "BY"
  ],
  [
    "America/Belize",
    "BZ"
  ],
  [
    "America/St_Johns",
    "CA",
    "Newfoundland, Labrador (SE)"
  ],
  [
    "America/Halifax",
    "CA",
    "Atlantic - NS (most areas), PE"
  ],
  [
    "America/Glace_Bay",
    "CA",
    "Atlantic - NS (Cape Breton)"
  ],
  [
    "America/Moncton",
    "CA",
    "Atlantic - New Brunswick"
  ],
  [
    "America/Goose_Bay",
    "CA",
    "Atlantic - Labrador (most areas)"
  ],
  [
    "America/Blanc-Sablon",
    "CA",
    "AST - QC (Lower North Shore)"
  ],
  [
    "America/Toronto",
    "CA",
    "Eastern - ON & QC (most areas)"
  ],
  [
    "America/Iqaluit",
    "CA",
    "Eastern - NU (most areas)"
  ],
  [
    "America/Atikokan",
    "CA",
    "EST - ON (Atikokan), NU (Coral H)"
  ],
  [
    "America/Winnipeg",
    "CA",
    "EST - Manitoba, ON (northwest)"
  ],
  [
    "America/Resolute",
    "CA",
    "Central - NU (Resolute)"
  ],
  [
    "America/Rankin_Inlet",
    "CA",
    "Central - NU (central)"
  ],
  [
    "America/Regina",
    "CA",
    "CST - SK (most areas)"
  ],
  [
    "America/Swift_Current",
    "CA",
    "CST - SK (midwest)"
  ],
  [
    "America/Edmonton",
    "CA",
    "CST - AB, BC(E), NT(E), SK(W)"
  ],
  [
    "America/Cambridge_Bay",
    "CA",
    "Mountain - NU (west)"
  ],
  [
    "America/Inuvik",
    "CA",
    "CST - NT (west)"
  ],
  [
    "America/Vancouver",
    "CA",
    "MST - BC (most areas)"
  ],
  [
    "America/Creston",
    "CA",
    "MST - BC (Creston)"
  ],
  [
    "America/Dawson_Creek",
    "CA",
    "MST - BC (Dawson Cr, Ft St John)"
  ],
  [
    "America/Fort_Nelson",
    "CA",
    "MST - BC (Ft Nelson)"
  ],
  [
    "America/Whitehorse",
    "CA",
    "MST - Yukon (east)"
  ],
  [
    "America/Dawson",
    "CA",
    "MST - Yukon (west)"
  ],
  [
    "Indian/Cocos",
    "CC"
  ],
  [
    "Africa/Kinshasa",
    "CD",
    "Dem. Rep. of Congo (west)"
  ],
  [
    "Africa/Lubumbashi",
    "CD",
    "Dem. Rep. of Congo (east)"
  ],
  [
    "Africa/Bangui",
    "CF"
  ],
  [
    "Africa/Brazzaville",
    "CG"
  ],
  [
    "Europe/Zurich",
    "CH"
  ],
  [
    "Africa/Abidjan",
    "CI"
  ],
  [
    "Pacific/Rarotonga",
    "CK"
  ],
  [
    "America/Santiago",
    "CL",
    "most of Chile"
  ],
  [
    "America/Coyhaique",
    "CL",
    "Aysen Region"
  ],
  [
    "America/Punta_Arenas",
    "CL",
    "Magallanes Region"
  ],
  [
    "Pacific/Easter",
    "CL",
    "Easter Island"
  ],
  [
    "Africa/Douala",
    "CM"
  ],
  [
    "Asia/Shanghai",
    "CN",
    "Beijing Time"
  ],
  [
    "Asia/Urumqi",
    "CN",
    "Xinjiang Time"
  ],
  [
    "America/Bogota",
    "CO"
  ],
  [
    "America/Costa_Rica",
    "CR"
  ],
  [
    "America/Havana",
    "CU"
  ],
  [
    "Atlantic/Cape_Verde",
    "CV"
  ],
  [
    "America/Curacao",
    "CW"
  ],
  [
    "Indian/Christmas",
    "CX"
  ],
  [
    "Asia/Nicosia",
    "CY",
    "most of Cyprus"
  ],
  [
    "Asia/Famagusta",
    "CY",
    "Northern Cyprus"
  ],
  [
    "Europe/Prague",
    "CZ"
  ],
  [
    "Europe/Berlin",
    "DE",
    "most of Germany"
  ],
  [
    "Europe/Busingen",
    "DE",
    "Busingen"
  ],
  [
    "Africa/Djibouti",
    "DJ"
  ],
  [
    "Europe/Copenhagen",
    "DK"
  ],
  [
    "America/Dominica",
    "DM"
  ],
  [
    "America/Santo_Domingo",
    "DO"
  ],
  [
    "Africa/Algiers",
    "DZ"
  ],
  [
    "America/Guayaquil",
    "EC",
    "Ecuador (mainland)"
  ],
  [
    "Pacific/Galapagos",
    "EC",
    "Galapagos Islands"
  ],
  [
    "Europe/Tallinn",
    "EE"
  ],
  [
    "Africa/Cairo",
    "EG"
  ],
  [
    "Africa/El_Aaiun",
    "EH"
  ],
  [
    "Africa/Asmara",
    "ER"
  ],
  [
    "Europe/Madrid",
    "ES",
    "Spain (mainland)"
  ],
  [
    "Africa/Ceuta",
    "ES",
    "Ceuta, Melilla"
  ],
  [
    "Atlantic/Canary",
    "ES",
    "Canary Islands"
  ],
  [
    "Africa/Addis_Ababa",
    "ET"
  ],
  [
    "Europe/Helsinki",
    "FI"
  ],
  [
    "Pacific/Fiji",
    "FJ"
  ],
  [
    "Atlantic/Stanley",
    "FK"
  ],
  [
    "Pacific/Chuuk",
    "FM",
    "Chuuk/Truk, Yap"
  ],
  [
    "Pacific/Pohnpei",
    "FM",
    "Pohnpei/Ponape"
  ],
  [
    "Pacific/Kosrae",
    "FM",
    "Kosrae"
  ],
  [
    "Atlantic/Faroe",
    "FO"
  ],
  [
    "Europe/Paris",
    "FR"
  ],
  [
    "Africa/Libreville",
    "GA"
  ],
  [
    "Europe/London",
    "GB"
  ],
  [
    "America/Grenada",
    "GD"
  ],
  [
    "Asia/Tbilisi",
    "GE"
  ],
  [
    "America/Cayenne",
    "GF"
  ],
  [
    "Europe/Guernsey",
    "GG"
  ],
  [
    "Africa/Accra",
    "GH"
  ],
  [
    "Europe/Gibraltar",
    "GI"
  ],
  [
    "America/Nuuk",
    "GL",
    "most of Greenland"
  ],
  [
    "America/Danmarkshavn",
    "GL",
    "National Park (east coast)"
  ],
  [
    "America/Scoresbysund",
    "GL",
    "Scoresbysund/Ittoqqortoormiit"
  ],
  [
    "America/Thule",
    "GL",
    "Thule/Pituffik"
  ],
  [
    "Africa/Banjul",
    "GM"
  ],
  [
    "Africa/Conakry",
    "GN"
  ],
  [
    "America/Guadeloupe",
    "GP"
  ],
  [
    "Africa/Malabo",
    "GQ"
  ],
  [
    "Europe/Athens",
    "GR"
  ],
  [
    "Atlantic/South_Georgia",
    "GS"
  ],
  [
    "America/Guatemala",
    "GT"
  ],
  [
    "Pacific/Guam",
    "GU"
  ],
  [
    "Africa/Bissau",
    "GW"
  ],
  [
    "America/Guyana",
    "GY"
  ],
  [
    "Asia/Hong_Kong",
    "HK"
  ],
  [
    "America/Tegucigalpa",
    "HN"
  ],
  [
    "Europe/Zagreb",
    "HR"
  ],
  [
    "America/Port-au-Prince",
    "HT"
  ],
  [
    "Europe/Budapest",
    "HU"
  ],
  [
    "Asia/Jakarta",
    "ID",
    "Java, Sumatra"
  ],
  [
    "Asia/Pontianak",
    "ID",
    "Borneo (west, central)"
  ],
  [
    "Asia/Makassar",
    "ID",
    "Borneo (east, south), Sulawesi/Celebes, Bali, Nusa Tengarra, Timor (west)"
  ],
  [
    "Asia/Jayapura",
    "ID",
    "New Guinea (West Papua / Irian Jaya), Malukus/Moluccas"
  ],
  [
    "Europe/Dublin",
    "IE"
  ],
  [
    "Asia/Jerusalem",
    "IL"
  ],
  [
    "Europe/Isle_of_Man",
    "IM"
  ],
  [
    "Asia/Kolkata",
    "IN"
  ],
  [
    "Indian/Chagos",
    "IO"
  ],
  [
    "Asia/Baghdad",
    "IQ"
  ],
  [
    "Asia/Tehran",
    "IR"
  ],
  [
    "Atlantic/Reykjavik",
    "IS"
  ],
  [
    "Europe/Rome",
    "IT"
  ],
  [
    "Europe/Jersey",
    "JE"
  ],
  [
    "America/Jamaica",
    "JM"
  ],
  [
    "Asia/Amman",
    "JO"
  ],
  [
    "Asia/Tokyo",
    "JP"
  ],
  [
    "Africa/Nairobi",
    "KE"
  ],
  [
    "Asia/Bishkek",
    "KG"
  ],
  [
    "Asia/Phnom_Penh",
    "KH"
  ],
  [
    "Pacific/Tarawa",
    "KI",
    "Gilbert Islands"
  ],
  [
    "Pacific/Kanton",
    "KI",
    "Phoenix Islands"
  ],
  [
    "Pacific/Kiritimati",
    "KI",
    "Line Islands"
  ],
  [
    "Indian/Comoro",
    "KM"
  ],
  [
    "America/St_Kitts",
    "KN"
  ],
  [
    "Asia/Pyongyang",
    "KP"
  ],
  [
    "Asia/Seoul",
    "KR"
  ],
  [
    "Asia/Kuwait",
    "KW"
  ],
  [
    "America/Cayman",
    "KY"
  ],
  [
    "Asia/Almaty",
    "KZ",
    "most of Kazakhstan"
  ],
  [
    "Asia/Qyzylorda",
    "KZ",
    "Qyzylorda/Kyzylorda/Kzyl-Orda"
  ],
  [
    "Asia/Qostanay",
    "KZ",
    "Qostanay/Kostanay/Kustanay"
  ],
  [
    "Asia/Aqtobe",
    "KZ",
    "Aqtobe/Aktobe"
  ],
  [
    "Asia/Aqtau",
    "KZ",
    "Mangghystau/Mankistau"
  ],
  [
    "Asia/Atyrau",
    "KZ",
    "Atyrau/Atirau/Gur'yev"
  ],
  [
    "Asia/Oral",
    "KZ",
    "West Kazakhstan"
  ],
  [
    "Asia/Vientiane",
    "LA"
  ],
  [
    "Asia/Beirut",
    "LB"
  ],
  [
    "America/St_Lucia",
    "LC"
  ],
  [
    "Europe/Vaduz",
    "LI"
  ],
  [
    "Asia/Colombo",
    "LK"
  ],
  [
    "Africa/Monrovia",
    "LR"
  ],
  [
    "Africa/Maseru",
    "LS"
  ],
  [
    "Europe/Vilnius",
    "LT"
  ],
  [
    "Europe/Luxembourg",
    "LU"
  ],
  [
    "Europe/Riga",
    "LV"
  ],
  [
    "Africa/Tripoli",
    "LY"
  ],
  [
    "Africa/Casablanca",
    "MA"
  ],
  [
    "Europe/Monaco",
    "MC"
  ],
  [
    "Europe/Chisinau",
    "MD"
  ],
  [
    "Europe/Podgorica",
    "ME"
  ],
  [
    "America/Marigot",
    "MF"
  ],
  [
    "Indian/Antananarivo",
    "MG"
  ],
  [
    "Pacific/Majuro",
    "MH",
    "most of Marshall Islands"
  ],
  [
    "Pacific/Kwajalein",
    "MH",
    "Kwajalein"
  ],
  [
    "Europe/Skopje",
    "MK"
  ],
  [
    "Africa/Bamako",
    "ML"
  ],
  [
    "Asia/Yangon",
    "MM"
  ],
  [
    "Asia/Ulaanbaatar",
    "MN",
    "most of Mongolia"
  ],
  [
    "Asia/Hovd",
    "MN",
    "Bayan-Olgii, Hovd, Uvs"
  ],
  [
    "Asia/Macau",
    "MO"
  ],
  [
    "Pacific/Saipan",
    "MP"
  ],
  [
    "America/Martinique",
    "MQ"
  ],
  [
    "Africa/Nouakchott",
    "MR"
  ],
  [
    "America/Montserrat",
    "MS"
  ],
  [
    "Europe/Malta",
    "MT"
  ],
  [
    "Indian/Mauritius",
    "MU"
  ],
  [
    "Indian/Maldives",
    "MV"
  ],
  [
    "Africa/Blantyre",
    "MW"
  ],
  [
    "America/Mexico_City",
    "MX",
    "Central Mexico"
  ],
  [
    "America/Cancun",
    "MX",
    "Quintana Roo"
  ],
  [
    "America/Merida",
    "MX",
    "Campeche, Yucatan"
  ],
  [
    "America/Monterrey",
    "MX",
    "Durango; Coahuila, Nuevo Leon, Tamaulipas (most areas)"
  ],
  [
    "America/Matamoros",
    "MX",
    "Coahuila, Nuevo Leon, Tamaulipas (US border)"
  ],
  [
    "America/Chihuahua",
    "MX",
    "Chihuahua (most areas)"
  ],
  [
    "America/Ciudad_Juarez",
    "MX",
    "Chihuahua (US border - west)"
  ],
  [
    "America/Ojinaga",
    "MX",
    "Chihuahua (US border - east)"
  ],
  [
    "America/Mazatlan",
    "MX",
    "Baja California Sur, Nayarit (most areas), Sinaloa"
  ],
  [
    "America/Bahia_Banderas",
    "MX",
    "Bahia de Banderas"
  ],
  [
    "America/Hermosillo",
    "MX",
    "Sonora"
  ],
  [
    "America/Tijuana",
    "MX",
    "Baja California"
  ],
  [
    "Asia/Kuala_Lumpur",
    "MY",
    "Malaysia (peninsula)"
  ],
  [
    "Asia/Kuching",
    "MY",
    "Sabah, Sarawak"
  ],
  [
    "Africa/Maputo",
    "MZ"
  ],
  [
    "Africa/Windhoek",
    "NA"
  ],
  [
    "Pacific/Noumea",
    "NC"
  ],
  [
    "Africa/Niamey",
    "NE"
  ],
  [
    "Pacific/Norfolk",
    "NF"
  ],
  [
    "Africa/Lagos",
    "NG"
  ],
  [
    "America/Managua",
    "NI"
  ],
  [
    "Europe/Amsterdam",
    "NL"
  ],
  [
    "Europe/Oslo",
    "NO"
  ],
  [
    "Asia/Kathmandu",
    "NP"
  ],
  [
    "Pacific/Nauru",
    "NR"
  ],
  [
    "Pacific/Niue",
    "NU"
  ],
  [
    "Pacific/Auckland",
    "NZ",
    "most of New Zealand"
  ],
  [
    "Pacific/Chatham",
    "NZ",
    "Chatham Islands"
  ],
  [
    "Asia/Muscat",
    "OM"
  ],
  [
    "America/Panama",
    "PA"
  ],
  [
    "America/Lima",
    "PE"
  ],
  [
    "Pacific/Tahiti",
    "PF",
    "Society Islands"
  ],
  [
    "Pacific/Marquesas",
    "PF",
    "Marquesas Islands"
  ],
  [
    "Pacific/Gambier",
    "PF",
    "Gambier Islands"
  ],
  [
    "Pacific/Port_Moresby",
    "PG",
    "most of Papua New Guinea"
  ],
  [
    "Pacific/Bougainville",
    "PG",
    "Bougainville"
  ],
  [
    "Asia/Manila",
    "PH"
  ],
  [
    "Asia/Karachi",
    "PK"
  ],
  [
    "Europe/Warsaw",
    "PL"
  ],
  [
    "America/Miquelon",
    "PM"
  ],
  [
    "Pacific/Pitcairn",
    "PN"
  ],
  [
    "America/Puerto_Rico",
    "PR"
  ],
  [
    "Asia/Gaza",
    "PS",
    "Gaza Strip"
  ],
  [
    "Asia/Hebron",
    "PS",
    "West Bank"
  ],
  [
    "Europe/Lisbon",
    "PT",
    "Portugal (mainland)"
  ],
  [
    "Atlantic/Madeira",
    "PT",
    "Madeira Islands"
  ],
  [
    "Atlantic/Azores",
    "PT",
    "Azores"
  ],
  [
    "Pacific/Palau",
    "PW"
  ],
  [
    "America/Asuncion",
    "PY"
  ],
  [
    "Asia/Qatar",
    "QA"
  ],
  [
    "Indian/Reunion",
    "RE"
  ],
  [
    "Europe/Bucharest",
    "RO"
  ],
  [
    "Europe/Belgrade",
    "RS"
  ],
  [
    "Europe/Kaliningrad",
    "RU",
    "MSK-01 - Kaliningrad"
  ],
  [
    "Europe/Moscow",
    "RU",
    "MSK+00 - Moscow area"
  ],
  [
    "Europe/Simferopol",
    "UA",
    "Crimea"
  ],
  [
    "Europe/Kirov",
    "RU",
    "MSK+00 - Kirov"
  ],
  [
    "Europe/Volgograd",
    "RU",
    "MSK+00 - Volgograd"
  ],
  [
    "Europe/Astrakhan",
    "RU",
    "MSK+01 - Astrakhan"
  ],
  [
    "Europe/Saratov",
    "RU",
    "MSK+01 - Saratov"
  ],
  [
    "Europe/Ulyanovsk",
    "RU",
    "MSK+01 - Ulyanovsk"
  ],
  [
    "Europe/Samara",
    "RU",
    "MSK+01 - Samara, Udmurtia"
  ],
  [
    "Asia/Yekaterinburg",
    "RU",
    "MSK+02 - Urals"
  ],
  [
    "Asia/Omsk",
    "RU",
    "MSK+03 - Omsk"
  ],
  [
    "Asia/Novosibirsk",
    "RU",
    "MSK+04 - Novosibirsk"
  ],
  [
    "Asia/Barnaul",
    "RU",
    "MSK+04 - Altai"
  ],
  [
    "Asia/Tomsk",
    "RU",
    "MSK+04 - Tomsk"
  ],
  [
    "Asia/Novokuznetsk",
    "RU",
    "MSK+04 - Kemerovo"
  ],
  [
    "Asia/Krasnoyarsk",
    "RU",
    "MSK+04 - Krasnoyarsk area"
  ],
  [
    "Asia/Irkutsk",
    "RU",
    "MSK+05 - Irkutsk, Buryatia"
  ],
  [
    "Asia/Chita",
    "RU",
    "MSK+06 - Zabaykalsky"
  ],
  [
    "Asia/Yakutsk",
    "RU",
    "MSK+06 - Lena River"
  ],
  [
    "Asia/Khandyga",
    "RU",
    "MSK+06 - Tomponsky, Ust-Maysky"
  ],
  [
    "Asia/Vladivostok",
    "RU",
    "MSK+07 - Amur River"
  ],
  [
    "Asia/Ust-Nera",
    "RU",
    "MSK+07 - Oymyakonsky"
  ],
  [
    "Asia/Magadan",
    "RU",
    "MSK+08 - Magadan"
  ],
  [
    "Asia/Sakhalin",
    "RU",
    "MSK+08 - Sakhalin Island"
  ],
  [
    "Asia/Srednekolymsk",
    "RU",
    "MSK+08 - Sakha (E), N Kuril Is"
  ],
  [
    "Asia/Kamchatka",
    "RU",
    "MSK+09 - Kamchatka"
  ],
  [
    "Asia/Anadyr",
    "RU",
    "MSK+09 - Bering Sea"
  ],
  [
    "Africa/Kigali",
    "RW"
  ],
  [
    "Asia/Riyadh",
    "SA"
  ],
  [
    "Pacific/Guadalcanal",
    "SB"
  ],
  [
    "Indian/Mahe",
    "SC"
  ],
  [
    "Africa/Khartoum",
    "SD"
  ],
  [
    "Europe/Stockholm",
    "SE"
  ],
  [
    "Asia/Singapore",
    "SG"
  ],
  [
    "Atlantic/St_Helena",
    "SH"
  ],
  [
    "Europe/Ljubljana",
    "SI"
  ],
  [
    "Arctic/Longyearbyen",
    "SJ"
  ],
  [
    "Europe/Bratislava",
    "SK"
  ],
  [
    "Africa/Freetown",
    "SL"
  ],
  [
    "Europe/San_Marino",
    "SM"
  ],
  [
    "Africa/Dakar",
    "SN"
  ],
  [
    "Africa/Mogadishu",
    "SO"
  ],
  [
    "America/Paramaribo",
    "SR"
  ],
  [
    "Africa/Juba",
    "SS"
  ],
  [
    "Africa/Sao_Tome",
    "ST"
  ],
  [
    "America/El_Salvador",
    "SV"
  ],
  [
    "America/Lower_Princes",
    "SX"
  ],
  [
    "Asia/Damascus",
    "SY"
  ],
  [
    "Africa/Mbabane",
    "SZ"
  ],
  [
    "America/Grand_Turk",
    "TC"
  ],
  [
    "Africa/Ndjamena",
    "TD"
  ],
  [
    "Indian/Kerguelen",
    "TF"
  ],
  [
    "Africa/Lome",
    "TG"
  ],
  [
    "Asia/Bangkok",
    "TH"
  ],
  [
    "Asia/Dushanbe",
    "TJ"
  ],
  [
    "Pacific/Fakaofo",
    "TK"
  ],
  [
    "Asia/Dili",
    "TL"
  ],
  [
    "Asia/Ashgabat",
    "TM"
  ],
  [
    "Africa/Tunis",
    "TN"
  ],
  [
    "Pacific/Tongatapu",
    "TO"
  ],
  [
    "Europe/Istanbul",
    "TR"
  ],
  [
    "America/Port_of_Spain",
    "TT"
  ],
  [
    "Pacific/Funafuti",
    "TV"
  ],
  [
    "Asia/Taipei",
    "TW"
  ],
  [
    "Africa/Dar_es_Salaam",
    "TZ"
  ],
  [
    "Europe/Kyiv",
    "UA",
    "most of Ukraine"
  ],
  [
    "Africa/Kampala",
    "UG"
  ],
  [
    "Pacific/Midway",
    "UM",
    "Midway Islands"
  ],
  [
    "Pacific/Wake",
    "UM",
    "Wake Island"
  ],
  [
    "America/New_York",
    "US",
    "Eastern (most areas)"
  ],
  [
    "America/Detroit",
    "US",
    "Eastern - MI (most areas)"
  ],
  [
    "America/Kentucky/Louisville",
    "US",
    "Eastern - KY (Louisville area)"
  ],
  [
    "America/Kentucky/Monticello",
    "US",
    "Eastern - KY (Wayne)"
  ],
  [
    "America/Indiana/Indianapolis",
    "US",
    "Eastern - IN (most areas)"
  ],
  [
    "America/Indiana/Vincennes",
    "US",
    "Eastern - IN (Da, Du, K, Mn)"
  ],
  [
    "America/Indiana/Winamac",
    "US",
    "Eastern - IN (Pulaski)"
  ],
  [
    "America/Indiana/Marengo",
    "US",
    "Eastern - IN (Crawford)"
  ],
  [
    "America/Indiana/Petersburg",
    "US",
    "Eastern - IN (Pike)"
  ],
  [
    "America/Indiana/Vevay",
    "US",
    "Eastern - IN (Switzerland)"
  ],
  [
    "America/Chicago",
    "US",
    "Central (most areas)"
  ],
  [
    "America/Indiana/Tell_City",
    "US",
    "Central - IN (Perry)"
  ],
  [
    "America/Indiana/Knox",
    "US",
    "Central - IN (Starke)"
  ],
  [
    "America/Menominee",
    "US",
    "Central - MI (Wisconsin border)"
  ],
  [
    "America/North_Dakota/Center",
    "US",
    "Central - ND (Oliver)"
  ],
  [
    "America/North_Dakota/New_Salem",
    "US",
    "Central - ND (Morton rural)"
  ],
  [
    "America/North_Dakota/Beulah",
    "US",
    "Central - ND (Mercer)"
  ],
  [
    "America/Denver",
    "US",
    "Mountain (most areas)"
  ],
  [
    "America/Boise",
    "US",
    "Mountain - ID (south), OR (east)"
  ],
  [
    "America/Phoenix",
    "US",
    "MST - AZ (except Navajo)"
  ],
  [
    "America/Los_Angeles",
    "US",
    "Pacific"
  ],
  [
    "America/Anchorage",
    "US",
    "Alaska (most areas)"
  ],
  [
    "America/Juneau",
    "US",
    "Alaska - Juneau area"
  ],
  [
    "America/Sitka",
    "US",
    "Alaska - Sitka area"
  ],
  [
    "America/Metlakatla",
    "US",
    "Alaska - Annette Island"
  ],
  [
    "America/Yakutat",
    "US",
    "Alaska - Yakutat"
  ],
  [
    "America/Nome",
    "US",
    "Alaska (west)"
  ],
  [
    "America/Adak",
    "US",
    "Alaska - western Aleutians"
  ],
  [
    "Pacific/Honolulu",
    "US",
    "Hawaii"
  ],
  [
    "America/Montevideo",
    "UY"
  ],
  [
    "Asia/Samarkand",
    "UZ",
    "Uzbekistan (west)"
  ],
  [
    "Asia/Tashkent",
    "UZ",
    "Uzbekistan (east)"
  ],
  [
    "Europe/Vatican",
    "VA"
  ],
  [
    "America/St_Vincent",
    "VC"
  ],
  [
    "America/Caracas",
    "VE"
  ],
  [
    "America/Tortola",
    "VG"
  ],
  [
    "America/St_Thomas",
    "VI"
  ],
  [
    "Asia/Ho_Chi_Minh",
    "VN"
  ],
  [
    "Pacific/Efate",
    "VU"
  ],
  [
    "Pacific/Wallis",
    "WF"
  ],
  [
    "Pacific/Apia",
    "WS"
  ],
  [
    "Asia/Aden",
    "YE"
  ],
  [
    "Indian/Mayotte",
    "YT"
  ],
  [
    "Africa/Johannesburg",
    "ZA"
  ],
  [
    "Africa/Lusaka",
    "ZM"
  ],
  [
    "Africa/Harare",
    "ZW"
  ]
];
