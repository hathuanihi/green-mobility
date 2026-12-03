import 'api_client.dart';

class PlacePredictionModel {
  final String placeId;
  final String description;
  final String mainText;
  final String secondaryText;
  final double? lat;
  final double? lng;

  const PlacePredictionModel({
    required this.placeId,
    required this.description,
    required this.mainText,
    required this.secondaryText,
    this.lat,
    this.lng,
  });

  factory PlacePredictionModel.fromJson(Map<String, dynamic> json) {
    final desc = json['description']?.toString() ?? '';
    final main = json['mainText']?.toString();
    return PlacePredictionModel(
      placeId: json['placeId']?.toString() ?? '',
      description: desc,
      mainText: (main != null && main.isNotEmpty) ? main : desc,
      secondaryText: json['secondaryText']?.toString() ?? '',
      lat: (json['lat'] is num) ? (json['lat'] as num).toDouble() : double.tryParse(json['lat']?.toString() ?? ''),
      lng: (json['lng'] is num) ? (json['lng'] as num).toDouble() : double.tryParse(json['lng']?.toString() ?? ''),
    );
  }
}

class GeocodeResultModel {
  final String formattedAddress;
  final double lat;
  final double lng;
  final String placeId;

  const GeocodeResultModel({
    required this.formattedAddress,
    required this.lat,
    required this.lng,
    required this.placeId,
  });

  factory GeocodeResultModel.fromJson(Map<String, dynamic> json) {
    return GeocodeResultModel(
      formattedAddress: json['formattedAddress']?.toString() ?? '',
      lat: (json['lat'] is num) ? (json['lat'] as num).toDouble() : double.tryParse(json['lat']?.toString() ?? '0') ?? 0.0,
      lng: (json['lng'] is num) ? (json['lng'] as num).toDouble() : double.tryParse(json['lng']?.toString() ?? '0') ?? 0.0,
      placeId: json['placeId']?.toString() ?? '',
    );
  }
}

class MapApi {
  final ApiClient apiClient;

  MapApi({required this.apiClient});

  /// Tự động gợi ý địa điểm qua Backend Goong Places Autocomplete
  Future<List<PlacePredictionModel>> autocomplete(
    String input, {
    double? lat,
    double? lng,
  }) async {
    final response = await apiClient.dio.get(
      '/map/places/autocomplete',
      queryParameters: {
        'input': input,
        if (lat != null) 'lat': lat,
        if (lng != null) 'lng': lng,
      },
    );
    final data = response.data;
    if (data is Map<String, dynamic> && data['data'] is List) {
      return (data['data'] as List)
          .whereType<Map<String, dynamic>>()
          .map(PlacePredictionModel.fromJson)
          .toList();
    }
    return [];
  }

  /// Chuyển đổi địa chỉ văn bản thành tọa độ (lat, lng) qua Backend Goong Geocode
  Future<GeocodeResultModel?> geocode(String address) async {
    final response = await apiClient.dio.get(
      '/map/geocode',
      queryParameters: {'address': address},
    );
    final data = response.data;
    if (data is Map<String, dynamic> && data['data'] is Map<String, dynamic>) {
      return GeocodeResultModel.fromJson(data['data'] as Map<String, dynamic>);
    }
    return null;
  }

  /// Tra cứu địa chỉ văn bản từ tọa độ GPS
  Future<GeocodeResultModel?> reverseGeocode(double lat, double lng) async {
    final response = await apiClient.dio.get(
      '/map/reverse-geocode',
      queryParameters: {'lat': lat, 'lng': lng},
    );
    final data = response.data;
    if (data is Map<String, dynamic> && data['data'] is Map<String, dynamic>) {
      return GeocodeResultModel.fromJson(data['data'] as Map<String, dynamic>);
    }
    return null;
  }
}
