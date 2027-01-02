import 'dart:io' show Platform;
import 'dart:math';
import 'package:flutter/foundation.dart' show kIsWeb;
import 'package:dio/dio.dart';
import 'token_storage.dart';

/// Custom DioException có toString() chỉ trả về thông báo lỗi thân thiện tiếng Việt,
/// loại bỏ hoàn toàn chuỗi kỹ thuật "DioException [bad response]: ... Error: ...".
class ApiDioException extends DioException {
  final String userMessage;

  ApiDioException({
    required super.requestOptions,
    super.response,
    super.type,
    super.stackTrace,
    required this.userMessage,
  }) : super(error: userMessage, message: userMessage);

  @override
  String toString() => userMessage;
}

class ApiClient {
  static final Random _rng = Random.secure();

  static String generateIdempotencyKey() {
    final bytes = List<int>.generate(16, (_) => _rng.nextInt(256));
    bytes[6] = (bytes[6] & 0x0f) | 0x40;
    bytes[8] = (bytes[8] & 0x3f) | 0x80;
    String hex(int b) => b.toRadixString(16).padLeft(2, '0');
    final h = bytes.map(hex).join();
    return '${h.substring(0, 8)}-${h.substring(8, 12)}-${h.substring(12, 16)}-${h.substring(16, 20)}-${h.substring(20, 32)}';
  }

  static const String _envBaseUrl = String.fromEnvironment('API_BASE_URL');
  static const String _envWebBaseUrl = String.fromEnvironment('WEB_BASE_URL');

  static String get defaultBaseUrl {
    if (_envBaseUrl.isNotEmpty) {
      return _envBaseUrl;
    }
    if (kIsWeb) {
      return 'http://127.0.0.1:8080/api/v1';
    }
    try {
      if (Platform.isAndroid) {
        return 'http://10.0.2.2:8080/api/v1';
      }
    } catch (_) {
      // Platform check may fail on Web
    }
    return 'http://127.0.0.1:8080/api/v1';
  }

  /// Native WebSocket STOMP URL giữ nguyên context-path `/api/v1` của Spring Boot
  static String get defaultWsUrl {
    final base = defaultBaseUrl.endsWith('/')
        ? defaultBaseUrl.substring(0, defaultBaseUrl.length - 1)
        : defaultBaseUrl;
    if (base.startsWith('https://')) {
      return '${base.replaceFirst('https://', 'wss://')}/ws-native';
    }
    return '${base.replaceFirst('http://', 'ws://')}/ws-native';
  }

  /// Base URL của cổng Web (ưu tiên WEB_BASE_URL; mặc định dùng cùng host với API ở cổng 3000)
  static String get defaultWebBaseUrl {
    if (_envWebBaseUrl.isNotEmpty) {
      return _envWebBaseUrl.endsWith('/')
          ? _envWebBaseUrl.substring(0, _envWebBaseUrl.length - 1)
          : _envWebBaseUrl;
    }
    final apiUri = Uri.tryParse(defaultBaseUrl);
    if (apiUri != null && apiUri.hasScheme && apiUri.host.isNotEmpty) {
      final host = apiUri.host == '127.0.0.1' ? 'localhost' : apiUri.host;
      return '${apiUri.scheme}://$host:3000';
    }
    return 'http://localhost:3000';
  }

  /// Trích xuất thông báo lỗi gọn, sạch từ bất kỳ exception nào.
  static String extractErrorMessage(Object error) {
    if (error is ApiDioException) {
      return error.userMessage;
    }
    if (error is DioException) {
      return _parseDioErrorMessage(error);
    }
    return error
        .toString()
        .replaceFirst(RegExp(r'^Exception:\s*'), '')
        .trim();
  }

  static String _parseDioErrorMessage(DioException error) {
    final responseData = error.response?.data;
    final statusCode = error.response?.statusCode;

    if (responseData is Map<String, dynamic>) {
      final msg = responseData['message']?.toString().trim();

      // Chỉ trích xuất lỗi từng field khi đúng là lỗi validation từ GlobalExceptionHandler
      final fieldData = responseData['data'];
      if (statusCode == 400 &&
          msg == 'Dữ liệu đầu vào không hợp lệ' &&
          fieldData is Map &&
          fieldData.isNotEmpty) {
        final fieldMessages = fieldData.values
            .where((v) => v is String && v.trim().isNotEmpty)
            .map((v) => v.toString().trim())
            .toList();
        if (fieldMessages.isNotEmpty) {
          return fieldMessages.join('\n');
        }
      }

      if (msg != null && msg.isNotEmpty) {
        return msg;
      }

      final err = responseData['error']?.toString().trim();
      if (err != null && err.isNotEmpty && err != 'Bad Request' && err != 'Unauthorized' && err != 'Forbidden') {
        return err;
      }
    } else if (responseData is String && responseData.trim().isNotEmpty && !responseData.trim().startsWith('<')) {
      return responseData.trim();
    }

    if (error.type == DioExceptionType.connectionTimeout ||
        error.type == DioExceptionType.sendTimeout ||
        error.type == DioExceptionType.receiveTimeout) {
      return 'Kết nối máy chủ quá thời gian chờ. Vui lòng thử lại.';
    }
    if (error.type == DioExceptionType.connectionError) {
      return 'Không thể kết nối đến máy chủ. Vui lòng kiểm tra mạng.';
    }
    if (error.type == DioExceptionType.cancel) {
      return 'Yêu cầu đã bị hủy.';
    }

    switch (statusCode) {
      case 400:
        return 'Dữ liệu gửi lên không hợp lệ. Vui lòng kiểm tra lại.';
      case 401:
        return 'Phiên đăng nhập đã hết hạn hoặc thông tin chưa đúng. Vui lòng đăng nhập lại.';
      case 403:
        return 'Bạn không có quyền thực hiện thao tác này.';
      case 404:
        return 'Không tìm thấy dữ liệu yêu cầu.';
      case 409:
        return 'Dữ liệu bị xung đột hoặc đã tồn tại.';
      case 413:
        return 'Dung lượng tệp tải lên quá lớn.';
      default:
        if (statusCode != null && statusCode >= 500) {
          return 'Máy chủ đang gặp sự cố. Vui lòng thử lại sau.';
        }
        return 'Đã có lỗi xảy ra. Vui lòng thử lại.';
    }
  }

  final Dio dio;
  final TokenStorage tokenStorage;

  ApiClient({
    String? baseUrl,
    TokenStorage? tokenStorage,
  })  : tokenStorage = tokenStorage ?? TokenStorage(),
        dio = Dio(BaseOptions(
          baseUrl: baseUrl ?? defaultBaseUrl,
          connectTimeout: const Duration(seconds: 15),
          receiveTimeout: const Duration(seconds: 20),
          sendTimeout: const Duration(seconds: 30),
          headers: {
            'Content-Type': 'application/json',
            'Accept': 'application/json',
          },
        )) {
    _initInterceptors();
  }

  void _initInterceptors() {
    dio.interceptors.add(
      InterceptorsWrapper(
        onRequest: (options, handler) async {
          final token = await tokenStorage.getToken();
          if (token != null && token.isNotEmpty) {
            options.headers['Authorization'] = 'Bearer $token';
          }
          return handler.next(options);
        },
        onError: (DioException error, handler) {
          final errorMessage = _parseDioErrorMessage(error);
          final customError = ApiDioException(
            requestOptions: error.requestOptions,
            response: error.response,
            type: error.type,
            stackTrace: error.stackTrace,
            userMessage: errorMessage,
          );
          return handler.next(customError);
        },
      ),
    );
  }
}
