# Illuc design system

Design the first screen as a travel journal the owner is about to fill. Put the next useful action within reach. Use the same names, colour roles, logo and visual hierarchy on Android and the web.

## Identity

Use the folded paper plane in a deep teal rounded square from [the app icon](../assets/icon.svg). Pair it with a bold, tightly spaced "Illuc" wordmark. Draw secondary icons with rounded ends, 1.75 to 2 unit strokes on a 24 unit grid. Avoid emoji as controls.

Use travel imagery to give the interface character. For the first release use [the coastal illustration](../assets/coast.svg) with a warm sun, pale sky, distant hills and deep teal water. Crop wide for headers. Keep important details out of the edges. Ship artwork locally so opening a trip never contacts an image service. Keep text outside busy areas.

## Shared tokens

| Role | Light | Dark |
| --- | --- | --- |
| Canvas | #F5F7F6 | #101B1B |
| Surface | #FFFFFF | #192827 |
| Primary text | #132F30 | #EFF8F6 |
| Secondary text | #516769 | #ABC0BE |
| Divider | #DCE6E4 | #324745 |
| Action | #006D65 | #81E5D5 |
| On action | #FFFFFF | #092F2D |
| Selected | #D7F3ED | #1F4945 |
| Sunset accent | #F9A765 | #FFB47A |
| Error | #B42332 | #FFB4B9 |

- Use a humanist sans serif, system UI on web and Roboto on Android. Use 32/38 bold for page titles, 22/28 semibold for sections, 16/24 for body, 14/20 medium for controls and 13/18 for metadata. Sizes are CSS pixels or scalable sp. Use tabular numerals for times.
- Space on a 4 unit grid. Use 16 unit phone gutters, 24 to 40 on desktop, 16 to 24 within cards. Corners are 12 for fields, 16 for buttons and 24 for large surfaces. Use pills for compact selections. Keep shadows soft.
- Glass is reserved for floating controls over imagery. Start with an 85% opaque surface, a fine light edge and 16 unit blur. Use a solid surface without blur when unsupported, costly or reduced transparency is requested. Keep forms, dialogs, primary buttons and itinerary details opaque.
- Prefer 160 to 220 ms transitions. Respect reduced motion, colour scheme and font scaling. Provide visible keyboard focus, accessible names, 48 unit hit areas and at least 4.5:1 contrast for body text. Pair status colour with words or icons.

## Shared flows

1. **Sign in** with the instance password. Android also asks for the server URL. Use a scenic illustration and a compact sign-in form. Show connection failures separately from a wrong password.
2. **Trips** lists upcoming trips first with destination and dates. Use "New trip" for creation. For an empty account show "Where to next?" with one clear action. Never seed fake bookings or accounts.
3. **Itinerary** groups stops by local day. Use "Add stop", an ordered timeline, a compact date selector and plainly readable times, addresses and booking references. Expose editing, reordering and removal without requiring gestures. Confirm destructive actions. Keep drafts on failure.
4. On phones use one column, native back navigation and bottom sheets or full-screen forms. On wide screens use the available width for a trip list or day navigation beside details. Use inline feedback for offline, saving and conflict states.

Check the same overnight trip in both clients. Test a long destination name, missing optional fields, empty days, a failed save, dark mode and a narrow phone. On Android verify saved data after a cold start in airplane mode.
