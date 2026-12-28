-- A segment may be removed by editing a journey or by cascading its deletion.
-- Retained IDs keep their preferences even when the journey is reordered.
CREATE FUNCTION remove_event_travel_preferences() RETURNS TRIGGER AS $$
DECLARE
    endpoint TEXT := TG_ARGV[0] || ':' || OLD.id::text;
BEGIN
    DELETE FROM trip_travel_leg_preferences
    WHERE trip_id = OLD.trip_id AND (from_endpoint = endpoint OR to_endpoint = endpoint);
    RETURN OLD;
END;
$$ LANGUAGE plpgsql;

CREATE TRIGGER stay_travel_preferences_cleanup
AFTER DELETE ON trip_stays
FOR EACH ROW EXECUTE FUNCTION remove_event_travel_preferences('stay');

CREATE TRIGGER arrival_travel_preferences_cleanup
AFTER DELETE ON trip_transport_segments
FOR EACH ROW EXECUTE FUNCTION remove_event_travel_preferences('arrival');
