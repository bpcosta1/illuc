import type { TripSnapshot } from "../../api/types";

export type TripWrite = (request: () => Promise<TripSnapshot>, message: string) => Promise<boolean>;
