import 'package:core_model/core_model.dart';
import 'package:dio/dio.dart';
import 'api_client.dart';

class WalletApi {
  final ApiClient apiClient;

  WalletApi({required this.apiClient});

  Future<WalletBalanceModel> getBalance() async {
    final response = await apiClient.dio.get('/wallet');
    final data = response.data['data'] as Map<String, dynamic>;
    return WalletBalanceModel.fromJson(data);
  }

  Future<WalletTransactionsCursorResponse> getTransactions({
    String? type,
    String? cursor,
    int limit = 20,
  }) async {
    final query = <String, dynamic>{'limit': limit};
    if (type != null && type.isNotEmpty) query['type'] = type;
    if (cursor != null && cursor.isNotEmpty) query['cursor'] = cursor;

    final response = await apiClient.dio.get(
      '/wallet/transactions',
      queryParameters: query,
    );
    final data = response.data['data'] as Map<String, dynamic>;
    return WalletTransactionsCursorResponse.fromJson(data);
  }

  Future<TopupInitiateResponse> initiateTopup(
    int amountVnd,
    String gateway, {
    String? returnUrl,
    String? idempotencyKey,
  }) async {
    final req = TopupInitiateRequest(
      amountVnd: amountVnd,
      gateway: gateway,
      returnUrl: returnUrl,
    );
    final key = idempotencyKey ?? ApiClient.generateIdempotencyKey();
    try {
      final response = await apiClient.dio.post(
        '/wallet/topups',
        data: req.toJson(),
        options: Options(headers: {'Idempotency-Key': key}),
      );
      final data = response.data['data'] as Map<String, dynamic>;
      return TopupInitiateResponse.fromJson(data);
    } on DioException catch (e) {
      final msg = e.response?.data is Map<String, dynamic>
          ? e.response?.data['message']?.toString()
          : null;
      throw Exception(msg ?? 'Không thể khởi tạo giao dịch nạp tiền. Vui lòng thử lại.');
    }
  }

  /// Kiểm tra trạng thái thực tế của yêu cầu nạp tiền (PENDING / PAID / FAILED / EXPIRED).
  Future<String> getTopupStatus(String topupId) async {
    final response = await apiClient.dio.get('/wallet/topups/$topupId');
    final data = response.data['data'] as Map<String, dynamic>;
    return (data['status'] ?? 'PENDING').toString().toUpperCase();
  }
}
