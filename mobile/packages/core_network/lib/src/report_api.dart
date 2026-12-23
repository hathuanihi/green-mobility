import 'package:core_model/core_model.dart';
import 'api_client.dart';

class ReportApi {
  final ApiClient apiClient;

  ReportApi({required this.apiClient});

  Future<PersonalEsgReportModel> getPersonalReport({String period = 'WEEKLY'}) async {
    final response = await apiClient.dio.get(
      '/reports/personal',
      queryParameters: {'period': period},
    );
    return PersonalEsgReportModel.fromJson(
      response.data['data'] as Map<String, dynamic>,
    );
  }
}
