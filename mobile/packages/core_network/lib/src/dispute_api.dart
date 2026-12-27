import 'package:core_model/core_model.dart';
import 'api_client.dart';

class DisputeApi {
  final ApiClient apiClient;

  DisputeApi({required this.apiClient});

  Future<TripDisputeModel> createDispute({
    required String tripId,
    required String category,
    required String description,
  }) async {
    final res = await apiClient.dio.post(
      '/disputes',
      data: {
        'tripId': tripId,
        'category': category,
        'description': description,
        'evidenceUrls': <String>[],
      },
    );
    final data = res.data;
    if (data is Map<String, dynamic> && data['data'] != null) {
      return TripDisputeModel.fromJson(data['data'] as Map<String, dynamic>);
    }
    throw Exception('Không thể gửi khiếu nại');
  }

  Future<List<TripDisputeModel>> getMyDisputes() async {
    final res = await apiClient.dio.get('/disputes/my');
    final data = res.data;
    if (data is Map<String, dynamic> && data['data'] is List) {
      return (data['data'] as List)
          .map((e) => TripDisputeModel.fromJson(e as Map<String, dynamic>))
          .toList();
    }
    return [];
  }
}
