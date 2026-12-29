package app.illuc.backend.trips

import app.illuc.backend.itinerary.LocalMoment
import app.illuc.backend.itinerary.ValidatedMoment
import java.sql.Date
import java.sql.PreparedStatement
import java.sql.ResultSet
import java.sql.Time
import java.sql.Types
import java.time.LocalDate
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.util.UUID

private val timeFormatter = DateTimeFormatter.ofPattern("HH:mm")

internal fun ValidatedMoment.toDto(): LocalMoment = LocalMoment(
    date = date.toString(),
    time = time.format(timeFormatter),
    timeZone = timeZone,
)

internal fun setNullableDate(stmt: PreparedStatement, index: Int, value: LocalDate?) {
    if (value == null) stmt.setNull(index, Types.DATE) else stmt.setDate(index, Date.valueOf(value))
}

private fun setNullableTime(stmt: PreparedStatement, index: Int, value: LocalTime?) {
    if (value == null) stmt.setNull(index, Types.TIME) else stmt.setTime(index, Time.valueOf(value))
}

internal fun setNullableDouble(stmt: PreparedStatement, index: Int, value: Double?) {
    if (value == null) stmt.setNull(index, Types.DOUBLE) else stmt.setDouble(index, value)
}

internal fun setNullableInt(stmt: PreparedStatement, index: Int, value: Int?) {
    if (value == null) stmt.setNull(index, Types.INTEGER) else stmt.setInt(index, value)
}

internal fun setNullableUuid(stmt: PreparedStatement, index: Int, value: UUID?) {
    if (value == null) stmt.setNull(index, Types.OTHER) else stmt.setObject(index, value)
}

internal fun getNullableDouble(rs: ResultSet, column: String): Double? {
    val raw = rs.getObject(column) ?: return null
    return (raw as Number).toDouble()
}

internal fun setMoment(stmt: PreparedStatement, index: Int, moment: ValidatedMoment?) {
    setNullableDate(stmt, index, moment?.date)
    setNullableTime(stmt, index + 1, moment?.time)
    stmt.setString(index + 2, moment?.timeZone)
}

internal fun readMoment(rs: ResultSet, prefix: String): ValidatedMoment? {
    val date = rs.getDate("${prefix}_date")?.toLocalDate()
    val time = rs.getTime("${prefix}_time")?.toLocalTime()
    if (date == null || time == null) return null
    return ValidatedMoment(date, time, rs.getString("${prefix}_time_zone"))
}
