package app.illuc.backend.trips

import app.illuc.backend.itinerary.BookingReference
import java.sql.Connection
import java.util.UUID

internal data class LoadedTripBookings(
    val bookingsByTrip: Map<UUID, List<TripBooking>>,
    val projectedStopBookings: Map<UUID, List<BookingReference>>,
)

internal class TripBookingSnapshotReader(
    private val bookings: TripBookingDao,
    private val eventRepository: TripEventRepository,
) {
    fun loadBookingsAndLinksForTrips(conn: Connection, tripIds: List<UUID>): LoadedTripBookings {
        val bookingRecords = bookings.loadBookingRecords(conn, tripIds)
        if (bookingRecords.isEmpty()) {
            return LoadedTripBookings(emptyMap(), emptyMap())
        }

        val bookingIds = bookingRecords.map { it.id }
        val links = TripBookingStopLinks.loadLinks(conn, bookingIds)
        val bookingById = bookingRecords.associateBy { it.id }
        val stayIdsByBooking = eventRepository.loadBookingStayIds(conn, bookingIds)
        val transportIdsByBooking = eventRepository.loadBookingTransportIds(conn, bookingIds)
        val stopIdsByBooking = links
            .groupBy { it.bookingId }
            .mapValues { (_, bookingLinks) ->
                bookingLinks
                    .sortedWith(compareBy<BookingStopLink> { it.stopPosition }.thenBy { it.stopId.toString() })
                    .map { it.stopId.toString() }
            }

        val bookingsByTrip = mutableMapOf<UUID, MutableList<TripBooking>>()
        bookingRecords.forEach { record ->
            bookingsByTrip.computeIfAbsent(record.tripId) { mutableListOf() }.add(
                TripBooking(
                    id = record.id.toString(),
                    title = record.title,
                    category = record.category,
                    stopIds = stopIdsByBooking[record.id].orEmpty(),
                    stayIds = stayIdsByBooking[record.id].orEmpty(),
                    transportIds = transportIdsByBooking[record.id].orEmpty(),
                    provider = record.provider,
                    referenceCode = record.referenceCode,
                    url = record.url,
                    notes = record.notes,
                    start = record.start?.toDto(),
                    end = record.end?.toDto(),
                ),
            )
        }

        val projectedStopBookings = links
            .groupBy { it.stopId }
            .mapValues { (_, stopLinks) ->
                stopLinks
                    .mapNotNull { link ->
                        val booking = bookingById[link.bookingId] ?: return@mapNotNull null
                        val code = booking.referenceCode ?: return@mapNotNull null
                        Triple(link, booking, code)
                    }
                    .sortedWith(
                        compareBy<Triple<BookingStopLink, TripBookingRecord, String>> { it.first.bookingPosition }
                            .thenBy { it.second.createdAt }
                            .thenBy { it.second.id.toString() },
                    )
                    .map { (_, booking, code) ->
                        BookingReference(
                            id = booking.id.toString(),
                            provider = booking.provider,
                            referenceCode = code,
                            url = booking.url,
                            notes = booking.notes,
                        )
                    }
            }

        return LoadedTripBookings(
            bookingsByTrip = bookingsByTrip,
            projectedStopBookings = projectedStopBookings,
        )
    }
}
