import type { components, operations } from "./generated";

export type ExploreSuggestion = components["schemas"]["ExploreSuggestion"];
export type ExploreCategory = ExploreSuggestion["category"];
export type ExploreSection = ExploreSuggestion["section"];
export type ExploreResponse = components["schemas"]["ExploreResponse"];
export type ExploreDismissal = components["schemas"]["ExploreDismissal"];
export type ExploreQuery = NonNullable<operations["exploreTrip"]["parameters"]["query"]>;
