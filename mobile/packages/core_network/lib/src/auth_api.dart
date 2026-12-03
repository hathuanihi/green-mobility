import 'package:core_model/core_model.dart';
import 'package:dio/dio.dart';
import 'api_client.dart';

class AuthApi {
  final ApiClient apiClient;

  AuthApi({required this.apiClient});

  String _extractErrorMessage(DioException e, String fallback) {
    final data = e.response?.data;
    if (data is Map<String, dynamic>) {
      final msg = data['message']?.toString();
      if (msg != null && msg.trim().isNotEmpty) {
        return msg.trim();
      }
    }
    if (e.type == DioExceptionType.connectionTimeout ||
        e.type == DioExceptionType.receiveTimeout ||
        e.type == DioExceptionType.connectionError) {
      return 'Không thể kết nối tới máy chủ. Vui lòng kiểm tra mạng và thử lại.';
    }
    return fallback;
  }

  Future<AuthResponseModel> login({
    required String phoneNumber,
    required String password,
  }) async {
    try {
      final response = await apiClient.dio.post(
        '/auth/login',
        data: {
          'phoneNumber': phoneNumber.trim(),
          'password': password,
        },
      );

      final responseData = response.data;
      if (responseData is Map<String, dynamic> && responseData['data'] != null) {
        final authData = AuthResponseModel.fromJson(responseData['data']);
        await apiClient.tokenStorage.saveSession(
          token: authData.token,
          userId: authData.userId,
          role: authData.role,
        );
        return authData;
      }
      throw Exception('Dữ liệu phản hồi đăng nhập không hợp lệ');
    } on DioException catch (e) {
      throw Exception(_extractErrorMessage(e, 'Đăng nhập thất bại. Vui lòng kiểm tra lại thông tin.'));
    }
  }

  Future<AuthResponseModel> register({
    required String phoneNumber,
    required String password,
    required String fullName,
    String role = UserRole.driver,
  }) async {
    try {
      final response = await apiClient.dio.post(
        '/auth/register',
        data: {
          'phoneNumber': phoneNumber.trim(),
          'password': password,
          'fullName': fullName.trim(),
          'role': role,
        },
      );

      final responseData = response.data;
      if (responseData is Map<String, dynamic> && responseData['data'] != null) {
        final authData = AuthResponseModel.fromJson(responseData['data']);
        await apiClient.tokenStorage.saveSession(
          token: authData.token,
          userId: authData.userId,
          role: authData.role,
        );
        return authData;
      }
      throw Exception('Dữ liệu phản hồi đăng ký không hợp lệ');
    } on DioException catch (e) {
      throw Exception(_extractErrorMessage(e, 'Đăng ký thất bại. Vui lòng thử lại.'));
    }
  }

  Future<UserProfile> getCurrentUser() async {
    final response = await apiClient.dio.get('/auth/me');
    final responseData = response.data;
    if (responseData is Map<String, dynamic> && responseData['data'] != null) {
      return UserProfile.fromJson(responseData['data'] as Map<String, dynamic>);
    }
    throw Exception('Không thể tải hồ sơ tài khoản');
  }

  Future<void> logout() async {
    await apiClient.tokenStorage.clearSession();
  }
}
