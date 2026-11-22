package dev.kosuke.routeline.core

import com.google.transit.realtime.GtfsRealtime
import java.net.URI
import java.time.Instant

/** Decodes binary GTFS-Realtime protobuf payloads into [RealtimeSnapshot] models. */
object RealtimeDecoder {
    fun decode(bytes: ByteArray): RealtimeSnapshot {
        val message = GtfsRealtime.FeedMessage.parseFrom(bytes)
        val feedTimestamp = positiveTimestamp(
            hasValue = message.header.hasTimestamp(),
            epochSeconds = message.header.timestamp,
        )

        val vehicles = mutableListOf<VehicleSample>()
        val predictions = mutableListOf<TripPrediction>()
        val alerts = mutableListOf<ServiceAlert>()

        for (entity in message.entityList) {
            if (entity.isDeleted) continue
            if (entity.hasVehicle()) {
                decodeVehicle(entity.id, entity.vehicle)?.let(vehicles::add)
            }
            if (entity.hasTripUpdate()) {
                predictions.add(decodeTripUpdate(entity.id, entity.tripUpdate))
            }
            if (entity.hasAlert()) {
                alerts.add(decodeAlert(entity.id, entity.alert))
            }
        }

        return RealtimeSnapshot(
            feedTimestamp = feedTimestamp,
            vehicles = vehicles,
            predictions = predictions,
            alerts = alerts,
        )
    }

    private fun decodeVehicle(
        entityId: String,
        vehicle: GtfsRealtime.VehiclePosition,
    ): VehicleSample? {
        if (!vehicle.hasPosition()) return null
        val pos = vehicle.position
        val lat = pos.latitude.toDouble()
        val lon = pos.longitude.toDouble()
        if (!lat.isFinite() || !lon.isFinite()) return null
        val trip = if (vehicle.hasTrip()) vehicle.trip else null
        val desc = if (vehicle.hasVehicle()) vehicle.vehicle else null

        return VehicleSample(
            entityId = entityId,
            vehicleId = desc?.id ?: "",
            label = desc?.label ?: "",
            tripId = trip?.tripId ?: "",
            routeId = trip?.routeId ?: "",
            directionId = if (trip != null && trip.hasDirectionId()) trip.directionId else null,
            startDate = trip?.startDate ?: "",
            latitude = lat,
            longitude = lon,
            bearing = if (pos.hasBearing()) pos.bearing.toDouble().takeIf { it.isFinite() } else null,
            speed = if (pos.hasSpeed()) pos.speed.toDouble().takeIf { it.isFinite() } else null,
            timestamp = positiveTimestamp(vehicle.hasTimestamp(), vehicle.timestamp),
            currentStopSequence = if (vehicle.hasCurrentStopSequence()) vehicle.currentStopSequence else null,
            stopId = if (vehicle.hasStopId()) vehicle.stopId else "",
        )
    }

    private fun decodeTripUpdate(
        entityId: String,
        update: GtfsRealtime.TripUpdate,
    ): TripPrediction {
        val trip = update.trip
        val desc = if (update.hasVehicle()) update.vehicle else null
        val stops = update.stopTimeUpdateList.map { stu ->
            val skipped = stu.hasScheduleRelationship() &&
                stu.scheduleRelationship == GtfsRealtime.TripUpdate.StopTimeUpdate.ScheduleRelationship.SKIPPED
            StopPrediction(
                sequence = if (stu.hasStopSequence()) stu.stopSequence else null,
                stopId = if (stu.hasStopId()) stu.stopId else "",
                arrival = if (stu.hasArrival()) {
                    positiveTimestamp(stu.arrival.hasTime(), stu.arrival.time)
                } else {
                    null
                },
                departure = if (stu.hasDeparture()) {
                    positiveTimestamp(stu.departure.hasTime(), stu.departure.time)
                } else {
                    null
                },
                arrivalDelay = if (stu.hasArrival() && stu.arrival.hasDelay()) stu.arrival.delay else null,
                departureDelay = if (stu.hasDeparture() && stu.departure.hasDelay()) stu.departure.delay else null,
                scheduleRelationship = if (stu.hasScheduleRelationship()) stu.scheduleRelationship.name else "",
                skipped = skipped,
            )
        }

        return TripPrediction(
            entityId = entityId,
            tripId = trip.tripId,
            routeId = trip.routeId,
            directionId = if (trip.hasDirectionId()) trip.directionId else null,
            startDate = trip.startDate,
            startTime = if (trip.hasStartTime()) trip.startTime else "",
            scheduleRelationship = if (trip.hasScheduleRelationship()) trip.scheduleRelationship.name else "",
            vehicleId = desc?.id ?: "",
            timestamp = positiveTimestamp(update.hasTimestamp(), update.timestamp),
            delay = if (update.hasDelay()) update.delay else null,
            stops = stops,
        )
    }

    private fun decodeAlert(entityId: String, alert: GtfsRealtime.Alert): ServiceAlert {
        @Suppress("DEPRECATION")
        val rawPeriods = alert.activePeriodList.ifEmpty { alert.communicationPeriodList }
        val periods = rawPeriods.map { range ->
            AlertPeriod(
                start = positiveTimestamp(range.hasStart(), range.start),
                end = positiveTimestamp(range.hasEnd(), range.end),
            )
        }

        val routes = LinkedHashSet<String>()
        val stops = LinkedHashSet<String>()
        for (selector in alert.informedEntityList) {
            if (selector.hasRouteId() && selector.routeId.isNotEmpty()) {
                routes.add(selector.routeId)
            }
            if (selector.hasStopId() && selector.stopId.isNotEmpty()) {
                stops.add(selector.stopId)
            }
        }

        val url = if (alert.hasUrl()) parseValidUri(translatedText(alert.url)) else null

        return ServiceAlert(
            entityId = entityId,
            header = if (alert.hasHeaderText()) translatedText(alert.headerText) else "",
            detail = if (alert.hasDescriptionText()) translatedText(alert.descriptionText) else "",
            cause = if (alert.hasCause()) alert.cause.name else "",
            effect = if (alert.hasEffect()) alert.effect.name else "",
            url = url,
            activePeriods = periods,
            routeIds = routes.toList(),
            stopIds = stops.toList(),
        )
    }

    private fun translatedText(ts: GtfsRealtime.TranslatedString): String {
        val translations = ts.translationList
        if (translations.isEmpty()) return ""
        val preferred = translations.firstOrNull { t ->
            t.language.isEmpty() || t.language.startsWith("en", ignoreCase = true)
        }
        return (preferred ?: translations.first()).text
    }

    private fun parseValidUri(raw: String): String? {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return null
        return try {
            val uri = URI(trimmed)
            if (uri.scheme.isNullOrBlank()) null else trimmed
        } catch (_: Exception) {
            null
        }
    }

    private fun positiveTimestamp(hasValue: Boolean, epochSeconds: Long): Instant? =
        if (hasValue && epochSeconds in 1L..Instant.MAX.epochSecond) {
            Instant.ofEpochSecond(epochSeconds)
        } else {
            null
        }
}
