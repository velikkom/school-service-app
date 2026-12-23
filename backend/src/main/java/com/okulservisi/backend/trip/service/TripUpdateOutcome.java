package com.okulservisi.backend.trip.service;

import com.okulservisi.backend.trip.entity.Trip;
import com.okulservisi.backend.user.entity.User;
import java.time.LocalTime;
import java.util.Objects;

/**
 * §21 düzenlemesinin sonucu: kaydedilmiş sefer + düzenleme öncesi değerler (bildirim metinleri ve §33 toplu özet
 * için). {@code previousVersion} olay anahtarlarında kullanılır ({@code trip:{id}:v{version}:...}).
 */
public record TripUpdateOutcome(
        Trip trip,
        int previousVersion,
        LocalTime previousTime,
        Long previousVehicleId,
        User previousDriverUser,
        User previousHostessUser) {

    public boolean timeChanged() {
        return !Objects.equals(previousTime, trip.getPlannedStartTime());
    }

    public boolean vehicleChanged() {
        return !previousVehicleId.equals(trip.getVehicle().getId());
    }

    public boolean driverChanged() {
        return !Objects.equals(idOf(previousDriverUser), idOf(trip.getDriver().getUser()));
    }

    public boolean hostessChanged() {
        User current = trip.getHostess() == null ? null : trip.getHostess().getUser();
        return !Objects.equals(idOf(previousHostessUser), idOf(current));
    }

    public boolean anyChange() {
        return timeChanged() || vehicleChanged() || driverChanged() || hostessChanged();
    }

    private static Long idOf(User user) {
        return user == null ? null : user.getId();
    }
}
