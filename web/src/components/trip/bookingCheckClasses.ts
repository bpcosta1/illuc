const bookingCheckLayout =
  "flex items-start gap-3 px-3 py-2 rounded-field bg-surface border border-solid border-divider " +
  "[&_input[type=checkbox]]:mt-0.5 [&_input[type=checkbox]]:size-4.5 " +
  "[&_input[type=checkbox]]:shrink-0 [&_input[type=checkbox]]:accent-action [&_input[type=checkbox]]:cursor-pointer";

export const bookingCheckClass = `${bookingCheckLayout} cursor-pointer`;
export const bookingDisabledCheckClass = `${bookingCheckLayout} cursor-default opacity-85`;
