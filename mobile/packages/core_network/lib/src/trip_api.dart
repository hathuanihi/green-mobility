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

  /// Lấy lịch sử chuyến đi của khách hàng (mới nhất -> cũ nhất)
  Future<List<TripModel>> getCustomerTripHistory({int limit = 50}) async {
    final response = await apiClient.dio.get(
      '/trips/history',
      queryParameters: {'limit': limit},
    );
    final raw = response.data is Map<String, dynamic> ? response.data['data'] : null;
    if (raw is List) {
      return raw.whereType<Map<String, dynamic>>().map(TripModel.fromJson).toList();
    }
    return const [];
  }

  /// Lấy lịch sử chuyến đi của tài xế (mới nhất -> cũ nhất)
  Future<List<TripModel>> getDriverTripHistory({int limit = 50}) async {
    final response = await apiClient.dio.get(
      '/driver/trips/history',
      queryParameters: {'limit': limit},
    );
    final raw = response.data is Map<String, dynamic> ? response.data['data'] : null;
    if (raw is List) {
      return raw.whereType<Map<String, dynamic>>().map(TripModel.fromJson).toList();
    }
    return const [];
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

  /// Lấy danh sách chiến dịch khuyến mãi nền tảng đang hoạt động
  Future<List<PublicPromoModel>> getActivePromos({String? vehicleType}) async {
    final response = await apiClient.dio.get(
      '/pricing/promos/active',
      queryParameters: {
        if (vehicleType != null && vehicleType.isNotEmpty) 'vehicleType': vehicleType,
      },
    );
    final raw = response.data is Map<String, dynamic> ? response.data['data'] : null;
    if (raw is List) {
      return raw
          .whereType<Map<String, dynamic>>()
          .map(PublicPromoModel.fromJson)
          .toList();
    }
    return const [];
  }
}

class PublicPromoModel {
  final String code;
  final String title;
  final String? description;
  final String discountType;
  final double discountValue;
  final double? maxDiscountVnd;
  final double minFareVnd;
  final int remainingUses;

  const PublicPromoModel({
    required this.code,
    required this.title,
    this.description,
    required this.discountType,
    required this.discountValue,
    this.maxDiscountVnd,
    required this.minFareVnd,
    required this.remainingUses,
  });

  factory PublicPromoModel.fromJson(Map<String, dynamic> json) {
    double toDouble(dynamic v) => v is num ? v.toDouble() : double.tryParse(v?.toString() ?? '') ?? 0.0;
    return PublicPromoModel(
      code: (json['code'] ?? '').toString(),
      title: (json['title'] ?? '').toString(),
      description: json['description']?.toString(),
      discountType: (json['discountType'] ?? 'FIXED_VND').toString(),
      discountValue: toDouble(json['discountValue']),
      maxDiscountVnd: json['maxDiscountVnd'] != null ? toDouble(json['maxDiscountVnd']) : null,
      minFareVnd: toDouble(json['minFareVnd']),
      remainingUses: (json['remainingUses'] is num)
          ? (json['remainingUses'] as num).toInt()
          : int.tryParse(json['remainingUses']?.toString() ?? '0') ?? 0,
    );
  }
}

