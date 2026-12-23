import 'package:core_model/core_model.dart';
import 'api_client.dart';

class GamificationApi {
  final ApiClient apiClient;

  GamificationApi({required this.apiClient});

  Future<GamificationProfileModel> getProfile() async {
    final response = await apiClient.dio.get('/gamification/profile');
    return GamificationProfileModel.fromJson(
      response.data['data'] as Map<String, dynamic>,
    );
  }

  Future<LeaderboardResponseModel> getLeaderboard({
    String period = 'WEEKLY',
    String? role,
    int limit = 20,
  }) async {
    final query = <String, dynamic>{'period': period, 'limit': limit};
    if (role != null && role.isNotEmpty) {
      query['role'] = role;
    }
    final response = await apiClient.dio.get(
      '/gamification/leaderboard',
      queryParameters: query,
    );
    return LeaderboardResponseModel.fromJson(
      response.data['data'] as Map<String, dynamic>,
    );
  }

  Future<List<EcoBadgeModel>> getBadges() async {
    final response = await apiClient.dio.get('/gamification/badges');
    final list = (response.data['data'] as List<dynamic>?) ?? [];
    return list
        .map((e) => EcoBadgeModel.fromJson(e as Map<String, dynamic>))
        .toList();
  }

  Future<GamificationProfileModel> syncProfile() async {
    final response = await apiClient.dio.post('/gamification/sync');
    return GamificationProfileModel.fromJson(
      response.data['data'] as Map<String, dynamic>,
    );
  }
}
