import 'package:core_model/core_model.dart';
import 'api_client.dart';

class TripApi {
  final ApiClient apiClient;

  TripApi({required this.apiClient});

  /// Dự toán cước phí và lượng phát thải CO2 giảm thiểu
  Future<TripEstimateModel> estimateTrip(TripEstimateRequestModel request) async {
    final response = await apiClient.dio.post(
      '/trips/estimate',
      data: request.toJson(),
    );

    final responseData = response.data;
    if (responseData is Map<String, dynamic> && responseData['data'] != null) {
      return TripEstimateModel.fromJson(responseData['data'] as Map<String, dynamic>);
    }
    throw Exception('Không thể dự toán cước phí và lộ trình');
  }

  /// Khách hàng tạo yêu cầu đặt xe điện mới (Kích hoạt Matching Engine)
  Future<TripModel> requestTrip(TripRequestModel request) async {
    final response = await apiClient.dio.post(
      '/trips/request',
      data: request.toJson(),
    );

    final responseData = response.data;
    if (responseData is Map<String, dynamic> && responseData['data'] != null) {
      return TripModel.fromJson(responseData['data'] as Map<String, dynamic>);
    }
    throw Exception('Không thể tạo yêu cầu đặt xe');
  }

  /// Lấy chuyến đi đang diễn ra (nếu có) của khách hàng hiện tại
  Future<TripModel?> getCurrentTrip() async {
    final response = await apiClient.dio.get('/trips/current');

    final responseData = response.data;
    if (responseData is Map<String, dynamic> && responseData['data'] != null) {
      return TripModel.fromJson(responseData['data'] as Map<String, dynamic>);
    }
    return null;
  }

  /// Tra cứu thông tin chi tiết và tiến trình chuyến đi
  Future<TripModel> getTripDetails(String tripId) async {
    final response = await apiClient.dio.get('/trips/$tripId');

    final responseData = response.data;
    if (responseData is Map<String, dynamic> && responseData['data'] != null) {
      return TripModel.fromJson(responseData['data'] as Map<String, dynamic>);
    }
    throw Exception('Không tìm thấy thông tin chuyến xe');
  }

  /// Khách hàng hoặc tài xế hủy chuyến xe
  Future<TripModel> cancelTrip(String tripId, {String? reason}) async {
    final response = await apiClient.dio.post(
      '/trips/$tripId/cancel',
      data: {
        'cancelReason': reason ?? 'Người dùng yêu cầu hủy',
      },
    );

    final responseData = response.data;
    if (responseData is Map<String, dynamic> && responseData['data'] != null) {
      return TripModel.fromJson(responseData['data'] as Map<String, dynamic>);
    }
    throw Exception('Hủy chuyến xe thất bại');
  }

  /// Tra cứu trạng thái tracking trực tiếp qua REST (Fallback khi mất WebSocket)
  Future<TripTrackingModel> getTracking(String tripId) async {
    final response = await apiClient.dio.get('/trips/$tripId/tracking');

    final responseData = response.data;
    if (responseData is Map<String, dynamic> && responseData['data'] != null) {
      return TripTrackingModel.fromJson(responseData['data'] as Map<String, dynamic>);
    }
    throw Exception('Không tìm thấy thông tin tracking chuyến xe');
  }

  /// Lấy trạng thái mô phỏng di chuyển (1 phút = 1 giây) của chuyến đi
  Future<TripSimulationStatusModel> getTripSimulation(String tripId) async {
    final response = await apiClient.dio.get('/trips/$tripId/simulation');
    final responseData = response.data;
    if (responseData is Map<String, dynamic> && responseData['data'] != null) {
      return TripSimulationStatusModel.fromJson(responseData['data'] as Map<String, dynamic>);
    }
    throw Exception('Không thể tải trạng thái mô phỏng');
  }

  /// Lấy lộ trình định tuyến hiện tại của chuyến xe (polyline & turn-by-turn steps)
  Future<RoutingResultModel> getRoute(String tripId) async {
    final response = await apiClient.dio.get('/trips/$tripId/route');

    final responseData = response.data;
    if (responseData is Map<String, dynamic> && responseData['data'] != null) {
      return RoutingResultModel.fromJson(responseData['data'] as Map<String, dynamic>);
    }
    throw Exception('Không thể tải lộ trình chuyến xe');
  }

  /// Tạo hoặc lấy liên kết chia sẻ hành trình cho người thân (token 256-bit)
  Future<TripShareLinkModel> createShareLink(String tripId) async {
    final response = await apiClient.dio.post('/trips/$tripId/share');
    final responseData = response.data;
    if (responseData is Map<String, dynamic> && responseData['data'] != null) {
      return TripShareLinkModel.fromJson(responseData['data'] as Map<String, dynamic>);
    }
    throw Exception('Không thể tạo liên kết chia sẻ hành trình');
  }

  /// Thu hồi liên kết chia sẻ hành trình
  Future<void> revokeShareLink(String tripId) async {
    await apiClient.dio.delete('/trips/$tripId/share');
  }
}

