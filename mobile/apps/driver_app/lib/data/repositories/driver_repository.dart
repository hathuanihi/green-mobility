import 'package:core_model/core_model.dart';
import 'package:core_network/core_network.dart';

class DriverRepository {
  final DriverApi driverApi;

  DriverRepository({required this.driverApi});

  Future<DriverProfile> getProfile() async {
    return await driverApi.getProfile();
  }

  Future<DriverProfile> submitKyc(KycSubmissionModel submission) async {
    return await driverApi.submitKyc(submission);
  }

  Future<FaceVerifyResult> verifyShiftFace(String selfieFilePath) async {
    return await driverApi.verifyShiftFace(selfieFilePath);
  }

  Future<void> pingLocation(DriverLocationPingModel ping) async {
    await driverApi.pingLocation(ping);
  }

  Future<DriverLocationPingModel?> getLatestLocation() async {
    return await driverApi.getLatestLocation();
  }

  Future<DriverTripModel> acceptTrip(String tripId) async {
    return await driverApi.acceptTrip(tripId);
  }

  Future<void> declineTrip(String tripId, {String? reason}) async {
    await driverApi.declineTrip(tripId, reason: reason);
  }

  Future<TripModel?> getCurrentTrip() async {
    return await driverApi.getCurrentTrip();
  }

  Future<DispatchNotificationModel?> getPendingDispatch() async {
    return await driverApi.getPendingDispatch();
  }

  Future<void> endShift() async {
    await driverApi.endShift();
  }

  Future<DriverArrivingModel> startArriving(String tripId) async {
    return await driverApi.startArriving(tripId);
  }

  Future<DriverArriveModel> arriveAtPickup(String tripId) async {
    return await driverApi.arriveAtPickup(tripId);
  }

  Future<DriverStartTripModel> startTrip(String tripId) async {
    return await driverApi.startTrip(tripId);
  }

  Future<TripCompleteSummaryModel> completeTrip(String tripId) async {
    return await driverApi.completeTrip(tripId);
  }

  Future<DriverCancelModel> cancelTrip(String tripId, {String? reason}) async {
    return await driverApi.cancelTrip(tripId, reason: reason);
  }

  Future<TripTrackingModel> getTripTracking(String tripId) async {
    return await driverApi.getTripTracking(tripId);
  }

  Future<TripSimulationStatusModel> getTripSimulation(String tripId) async {
    return await driverApi.getTripSimulation(tripId);
  }

  Future<TripSimulationStatusModel> toggleTripSimulation(String tripId) async {
    return await driverApi.toggleTripSimulation(tripId);
  }

  Future<Map<String, dynamic>> syncGpsBatch(String tripId, List<GpsPointModel> points) async {
    return await driverApi.syncGpsBatch(tripId, points);
  }
}


