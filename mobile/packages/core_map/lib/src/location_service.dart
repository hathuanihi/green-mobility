import 'package:geolocator/geolocator.dart';

class CurrentCoordinates {
  final double lat;
  final double lng;

  const CurrentCoordinates({
    required this.lat,
    required this.lng,
  });
}

/// Helper dùng chung để xin quyền và lấy tọa độ GPS hiện tại của thiết bị.
class LocationService {
  static Future<CurrentCoordinates> getCurrentCoordinates() async {
    final serviceEnabled = await Geolocator.isLocationServiceEnabled();
    if (!serviceEnabled) {
      throw Exception('Dịch vụ định vị (GPS) đang tắt. Vui lòng bật vị trí trong Cài đặt.');
    }

    LocationPermission permission = await Geolocator.checkPermission();
    if (permission == LocationPermission.denied) {
      permission = await Geolocator.requestPermission();
      if (permission == LocationPermission.denied) {
        throw Exception('Bạn chưa cấp quyền truy cập vị trí cho ứng dụng.');
      }
    }

    if (permission == LocationPermission.deniedForever) {
      throw Exception('Quyền vị trí đã bị từ chối vĩnh viễn. Vui lòng bật lại trong Cài đặt > Green Mobility > Vị trí.');
    }

    try {
      final position = await Geolocator.getCurrentPosition(
        desiredAccuracy: LocationAccuracy.high,
        timeLimit: const Duration(seconds: 10),
      );
      return CurrentCoordinates(lat: position.latitude, lng: position.longitude);
    } catch (_) {
      final lastKnown = await Geolocator.getLastKnownPosition();
      if (lastKnown != null) {
        return CurrentCoordinates(lat: lastKnown.latitude, lng: lastKnown.longitude);
      }
      throw Exception('Không thể xác định tín hiệu GPS lúc này. Vui lòng thử lại.');
    }
  }
}
