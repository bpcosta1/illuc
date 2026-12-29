import { AlertIcon,PlusIcon } from "./Icons";
import { Modal } from "./Modal";
import { StopBasicsFields } from "./stop-form/StopBasicsFields";
import { StopBookingFields } from "./stop-form/StopBookingFields";
import { StopCategoryFields } from "./stop-form/StopCategoryFields";
import { StopConflictNotice } from "./stop-form/StopConflictNotice";
import { StopDurationFields } from "./stop-form/StopDurationFields";
import { StopLocalTimeFields } from "./stop-form/StopLocalTimeFields";
import { StopLocationFields } from "./stop-form/StopLocationFields";
import { StopNotesField } from "./stop-form/StopNotesField";
import { StopScheduleWarnings } from "./stop-form/StopScheduleWarnings";
import type { StopFormModalProps } from "./stop-form/types";
import { useStopForm } from "./stop-form/useStopForm";

export function StopFormModal({
  mode,
  trip,
  scheduleSnapshot,
  days = [],
  savedPlaces,
  tripBookings = [],
  estimatePreviewLegs,
  onTravelPreferenceSaved,
  travelPreferences,
  defaultDayDate,
  defaultCategory,
  initialStop,
  initialLocation,
  initialSavedPlaceId,
  revealCoordinates,
  mapsConfig,
  searchBias,
  searchScope,
  onClose,
  onSaved,
  onOpenBooking,
  onMoveStop,
  onReloadLatest,
}: StopFormModalProps) {
  const {
    api,
    formId,
    draft,
    setDraft,
    linkedBookingIds,
    newBookings,
    setNewBookings,
    ticketLabelsByBookingId,
    isTransport,
    isLodging,
    tripDaySlots,
    showCategoryPicker,
    setShowCategoryPicker,
    showCoordinates,
    setShowCoordinates,
    showArrivalLocation,
    setShowArrivalLocation,
    setShowExtendedSchedule,
    showScheduleSection,
    keptConflicts,
    setKeptConflicts,
    dateLabel,
    baseRevision,
    submitError,
    conflict,
    saving,
    reloading,
    linkedSavedPlace,
    errorFor,
    schedulePreview,
    parsedDurationMinutes,
    plannedEnd,
    neighborPreview,
    savePreviewMode,
    bookingTimingWarnings,
    applyDurationMinutes,
    clearPlannedDuration,
    handleAdjustFromPreview,
    handleCancel,
    updateLocation,
    pickLocation,
    handleCategoryChange,
    handleCustomAddressChange,
    handleCopySavedNote,
    updateNewBooking,
    removeNewBooking,
    toggleLinkedBooking,
    handleSubmit,
    handleReloadKeepDraft,
    handleDiscardAndReload,
    submitLabel,
    startLabel,
    endLabel,
  } = useStopForm({
    mode,
    initialStop,
    trip,
    defaultDayDate,
    defaultCategory,
    initialLocation,
    initialSavedPlaceId,
    tripBookings,
    revealCoordinates,
    savedPlaces,
    days,
    travelPreferences,
    estimatePreviewLegs,
    scheduleSnapshot,
    onTravelPreferenceSaved,
    onClose,
    onSaved,
    onReloadLatest,
  });

  return (
    <Modal
      title={mode === "create" ? "Add stop" : "Edit stop"}
      subtitle={mode === "edit" ? trip.title : undefined}
      onClose={saving ? () => undefined : onClose}
      size="wide"
      classes={{
        backdrop: "min-[960px]:justify-end min-[960px]:p-0",
        panel: "modal-panel--stop min-[960px]:h-dvh min-[960px]:max-h-dvh min-[960px]:w-[min(510px,100%)] min-[960px]:rounded-none",
        header: mode === "create" ? "border-0! pb-0" : undefined,
        title: mode === "create" ? "text-[2rem] tracking-[-0.06em]" : undefined,
        footer: mode === "create" ? "border-0! [&_.btn]:min-h-[52px] [&_.btn]:flex-1" : undefined,
      }}
      footer={
        <div className="flex flex-wrap items-center justify-end gap-2.5">
          <button
            type="button"
            className="btn btn-secondary"
            onClick={handleCancel}
            disabled={saving}
          >
            Cancel
          </button>
          <button
            type="submit"
            form={formId}
            className="btn btn-primary"
            disabled={saving || (Boolean(conflict) && !conflict?.reloadedSnapshot)}
          >
            {mode === "create" && <PlusIcon size={18} />}
            <span>{submitLabel}</span>
          </button>
        </div>
      }
    >
      <form
        id={formId}
        onSubmit={(e) => void handleSubmit(e)}
        className={`flex flex-col gap-4 ${mode === "create"
          ? "[&_.place-search_.field-label]:mb-2 [&_.place-search_.field-label]:text-[1rem] [&_.place-search_.place-search-input [.plan-stage--island_&]:min-h-[var(--plan-control-size)] [.plan-stage--island_&]:px-2 [.plan-stage--island_&]:bg-[var(--plan-floating-bg)] [.plan-stage--island_&]:border-[var(--plan-floating-border)] [.plan-stage--island_&]:backdrop-filter-[blur(var(--glass-blur))_saturate(120%)] [.plan-stage--island_&:focus-within]:border-text-primary [.plan-stage--island_&_.input]:min-h-11 [.plan-stage--island_&_.input]:text-[1rem] [.plan-stage--island_&_.input]:text-ellipsis]:rounded-[12px]"
          : ""}`}
        noValidate
      >
        <StopConflictNotice
          conflict={conflict}
          baseRevision={baseRevision}
          handleReloadKeepDraft={handleReloadKeepDraft}
          reloading={reloading}
          handleDiscardAndReload={handleDiscardAndReload}
        />

        {submitError && (
          <div className="inline-banner inline-banner--error" role="alert">
            <AlertIcon size={18} />
            <span>{submitError}</span>
          </div>
        )}

        <StopCategoryFields
          draft={draft}
          showCategoryPicker={showCategoryPicker}
          setShowCategoryPicker={setShowCategoryPicker}
          handleCategoryChange={handleCategoryChange}
        />

        <StopLocationFields
          isTransport={isTransport}
          setShowArrivalLocation={setShowArrivalLocation}
          showArrivalLocation={showArrivalLocation}
          setShowCoordinates={setShowCoordinates}
          showCoordinates={showCoordinates}
          api={api}
          mapsConfig={mapsConfig}
          searchScope={searchScope}
          initialStop={initialStop}
          searchBias={searchBias}
          savedPlaces={savedPlaces}
          draft={draft}
          handleCustomAddressChange={handleCustomAddressChange}
          pickLocation={pickLocation}
          linkedSavedPlace={linkedSavedPlace}
          setDraft={setDraft}
          errorFor={errorFor}
          formId={formId}
          updateLocation={updateLocation}
        />

        <StopBasicsFields
          formId={formId}
          draft={draft}
          setDraft={setDraft}
          errorFor={errorFor}
          tripDaySlots={tripDaySlots}
          dateLabel={dateLabel}
          isTransport={isTransport}
          isLodging={isLodging}
          trip={trip}
        />

        <StopDurationFields
          isLodging={isLodging}
          formId={formId}
          draft={draft}
          clearPlannedDuration={clearPlannedDuration}
          isTransport={isTransport}
          showScheduleSection={showScheduleSection}
          setShowExtendedSchedule={setShowExtendedSchedule}
          parsedDurationMinutes={parsedDurationMinutes}
          applyDurationMinutes={applyDurationMinutes}
          errorFor={errorFor}
          plannedEnd={plannedEnd}
        />

        <StopScheduleWarnings
          bookingTimingWarnings={bookingTimingWarnings}
          neighborPreview={neighborPreview}
          keptConflicts={keptConflicts}
          setKeptConflicts={setKeptConflicts}
          handleAdjustFromPreview={handleAdjustFromPreview}
          initialStop={initialStop}
          onMoveStop={onMoveStop}
          onClose={onClose}
          onTravelPreferenceSaved={onTravelPreferenceSaved}
          saving={saving}
          savePreviewMode={savePreviewMode}
        />
        <StopLocalTimeFields
          showScheduleSection={showScheduleSection}
          isTransport={isTransport}
          isLodging={isLodging}
          schedulePreview={schedulePreview}
          draft={draft}
          setDraft={setDraft}
          trip={trip}
          startLabel={startLabel}
          formId={formId}
          errorFor={errorFor}
          endLabel={endLabel}
        />

        <StopBookingFields
          setNewBookings={setNewBookings}
          tripBookings={tripBookings}
          linkedBookingIds={linkedBookingIds}
          ticketLabelsByBookingId={ticketLabelsByBookingId}
          toggleLinkedBooking={toggleLinkedBooking}
          onOpenBooking={onOpenBooking}
          onClose={onClose}
          newBookings={newBookings}
          removeNewBooking={removeNewBooking}
          formId={formId}
          updateNewBooking={updateNewBooking}
          errorFor={errorFor}
        />

        <StopNotesField
          formId={formId}
          linkedSavedPlace={linkedSavedPlace}
          handleCopySavedNote={handleCopySavedNote}
          draft={draft}
          setDraft={setDraft}
          errorFor={errorFor}
        />
      </form>
    </Modal>
  );
}
