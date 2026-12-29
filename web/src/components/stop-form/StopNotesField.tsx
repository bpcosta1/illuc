import type { Dispatch, SetStateAction } from "react";
import type { SavedPlace } from "../../api/types";
import type { StopDraft } from "../../lib/drafts";
import { CopyIcon } from "../Icons";
import {
  btnLinkClass,
  fieldClass,
  fieldErrorClass,
  fieldHintClass,
  fieldLabelClass,
  fieldLabelRowClass,
  textareaClass,
} from "../uiClasses";

interface StopNotesFieldProps {
  formId: string;
  linkedSavedPlace: SavedPlace | undefined;
  handleCopySavedNote: () => void;
  draft: StopDraft;
  setDraft: Dispatch<SetStateAction<StopDraft>>;
  errorFor: (field: string) => string | undefined;
}

export function StopNotesField({
  formId,
  linkedSavedPlace,
  handleCopySavedNote,
  draft,
  setDraft,
  errorFor,
}: StopNotesFieldProps) {
  return (
    <>
      {/* Visit Notes - last input in the form */}
      <div className={fieldClass}>
        <div className={fieldLabelRowClass}>
          <label htmlFor={`${formId}-notes`} className={fieldLabelClass}>
            Notes
          </label>
          {linkedSavedPlace?.notes && (
            <button
              type="button"
              className={btnLinkClass()}
              onClick={handleCopySavedNote}
            >
              <CopyIcon size={14} />
              <span>Copy saved note</span>
            </button>
          )}
        </div>
        <textarea
          id={`${formId}-notes`}
          className={textareaClass}
          rows={3}
          value={draft.notes}
          onChange={(e) =>
            setDraft((prev) => ({ ...prev, notes: e.target.value }))
          }
          placeholder="Meeting point, entrance, or reminders..."
          maxLength={10000}
        />
        <p className={fieldHintClass}>Visible to all trip members.</p>
        {errorFor("notes") && (
          <p className={fieldErrorClass} role="alert">
            {errorFor("notes")}
          </p>
        )}
      </div>
    </>
  );
}
