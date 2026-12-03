import 'dart:async';
import 'dart:convert';
import 'package:flutter/foundation.dart';
import 'package:core_model/core_model.dart';
import 'package:stomp_dart_client/stomp.dart';
import 'package:stomp_dart_client/stomp_config.dart';
import 'package:stomp_dart_client/stomp_frame.dart';

class _ManagedSubscription {
  final String destination;
  final void Function(StompFrame) callback;
  void Function({Map<String, String>? unsubscribeHeaders})? activeUnsub;
  bool cancelled = false;

  _ManagedSubscription({
    required this.destination,
    required this.callback,
  });
}

/// Dịch vụ quản lý kết nối thời gian thực WebSocket qua STOMP Protocol.
/// Hỗ trợ hàng đợi đăng ký (subscription queue): mọi subscribe gọi trước khi STOMP kết nối xong
/// hoặc khi tự reconnect đều được tự động gắn lại ngay trong _onConnect.
class StompService {
  StompClient? _client;
  bool _isConnected = false;
  int _retryCount = 0;
  static const int maxRetries = 5;
  String? _lastWsUrl;
  String? _lastJwtToken;
  final List<_ManagedSubscription> _subscriptions = [];

  final ValueNotifier<bool> connectionStateNotifier = ValueNotifier<bool>(false);

  bool get isConnected => _isConnected;

  /// Kết nối tới STOMP WebSocket server với JWT Token
  void connect(String wsUrl, String jwtToken) {
    _lastWsUrl = wsUrl;
    _lastJwtToken = jwtToken;
    _retryCount = 0;

    _initAndActivate();
  }

  void _initAndActivate() {
    if (_lastWsUrl == null || _lastJwtToken == null) return;

    final token = _lastJwtToken!.startsWith('Bearer ') ? _lastJwtToken! : 'Bearer $_lastJwtToken';
    final headers = {'Authorization': token};

    _client?.deactivate();
    _client = StompClient(
      config: StompConfig(
        url: _lastWsUrl!,
        onConnect: _onConnect,
        onWebSocketError: _onWebSocketError,
        onStompError: _onStompError,
        onDisconnect: _onDisconnect,
        stompConnectHeaders: headers,
        webSocketConnectHeaders: headers,
        reconnectDelay: const Duration(seconds: 2),
      ),
    );

    _client?.activate();
  }

  void _onConnect(StompFrame frame) {
    _isConnected = true;
    _retryCount = 0;
    connectionStateNotifier.value = true;
    debugPrint('[StompService] STOMP kết nối thành công. Đang gắn ${_subscriptions.length} kênh...');
    for (final sub in List<_ManagedSubscription>.from(_subscriptions)) {
      if (!sub.cancelled && _client != null) {
        try {
          sub.activeUnsub = _client!.subscribe(
            destination: sub.destination,
            callback: sub.callback,
          );
        } catch (e) {
          debugPrint('[StompService] Lỗi đăng ký kênh ${sub.destination}: $e');
        }
      }
    }
  }

  void _onDisconnect(StompFrame frame) {
    _isConnected = false;
    connectionStateNotifier.value = false;
    for (final sub in _subscriptions) {
      sub.activeUnsub = null;
    }
    debugPrint('[StompService] STOMP đã ngắt kết nối.');
  }

  void _onWebSocketError(dynamic error) {
    debugPrint('[StompService] WebSocket Error: $error');
    _handleReconnect();
  }

  void _onStompError(StompFrame frame) {
    debugPrint('[StompService] STOMP Error: ${frame.body}');
  }

  void _handleReconnect() {
    _isConnected = false;
    connectionStateNotifier.value = false;
    if (_retryCount < maxRetries) {
      _retryCount++;
      debugPrint('[StompService] Đang thử kết nối lại lần $_retryCount/$maxRetries sau 2s...');
      Timer(const Duration(seconds: 2), () {
        if (!_isConnected && _lastWsUrl != null) {
          _initAndActivate();
        }
      });
    } else {
      debugPrint('[StompService] Đã đạt giới hạn số lần thử kết nối lại.');
    }
  }

  void Function({Map<String, String>? unsubscribeHeaders}) _registerSubscription(
    String destination,
    void Function(StompFrame) callback,
  ) {
    final managed = _ManagedSubscription(destination: destination, callback: callback);
    _subscriptions.add(managed);

    if (_client != null && _isConnected) {
      try {
        managed.activeUnsub = _client!.subscribe(
          destination: destination,
          callback: callback,
        );
      } catch (e) {
        debugPrint('[StompService] Sẽ tự đăng ký lại $destination khi kết nối xong: $e');
      }
    }

    return ({Map<String, String>? unsubscribeHeaders}) {
      managed.cancelled = true;
      _subscriptions.remove(managed);
      try {
        managed.activeUnsub?.call(unsubscribeHeaders: unsubscribeHeaders);
      } catch (_) {}
      managed.activeUnsub = null;
    };
  }

  /// Đăng ký lắng nghe một topic STOMP bất kỳ dưới dạng Stream JSON
  Stream<Map<String, dynamic>> subscribe(String destination) {
    final controller = StreamController<Map<String, dynamic>>();
    final unsub = _registerSubscription(destination, (StompFrame frame) {
      if (frame.body != null && !controller.isClosed) {
        try {
          final data = jsonDecode(frame.body!) as Map<String, dynamic>;
          controller.add(data);
        } catch (e) {
          debugPrint('[StompService] Lỗi parse message từ $destination: $e');
        }
      }
    });

    controller.onCancel = () {
      unsub();
      controller.close();
    };

    return controller.stream;
  }

  /// Khách hàng lắng nghe luồng vị trí GPS thời gian thực của tài xế
  void Function({Map<String, String>? unsubscribeHeaders})? subscribeDriverLocation(
    String driverId,
    Function(DriverLocationModel) onMessage,
  ) {
    return _registerSubscription('/topic/driver-location/$driverId', (StompFrame frame) {
      if (frame.body != null) {
        try {
          final data = jsonDecode(frame.body!) as Map<String, dynamic>;
          onMessage(DriverLocationModel.fromJson(data));
        } catch (e) {
          debugPrint('[StompService] Lỗi parse DriverLocationModel: $e');
        }
      }
    });
  }

  /// Lắng nghe cập nhật trạng thái chuyến xe (MATCHED, DRIVER_ARRIVING, ARRIVED, IN_TRIP, COMPLETED, CANCELLED)
  void Function({Map<String, String>? unsubscribeHeaders})? subscribeTripStatus(
    String tripId,
    Function(TripStatusUpdateModel) onMessage,
  ) {
    return _registerSubscription('/topic/trip/$tripId', (StompFrame frame) {
      if (frame.body != null) {
        try {
          final data = jsonDecode(frame.body!) as Map<String, dynamic>;
          onMessage(TripStatusUpdateModel.fromJson(data));
        } catch (e) {
          debugPrint('[StompService] Lỗi parse TripStatusUpdateModel: $e');
        }
      }
    });
  }

  /// Lắng nghe trạng thái mô phỏng di chuyển (1 phút = 1 giây) theo thời gian thực
  void Function({Map<String, String>? unsubscribeHeaders})? subscribeTripSimulation(
    String tripId,
    Function(TripSimulationStatusModel) onMessage,
  ) {
    return _registerSubscription('/topic/trip/$tripId/simulation', (StompFrame frame) {
      if (frame.body != null) {
        try {
          final data = jsonDecode(frame.body!) as Map<String, dynamic>;
          onMessage(TripSimulationStatusModel.fromJson(data));
        } catch (e) {
          debugPrint('[StompService] Lỗi parse TripSimulationStatusModel: $e');
        }
      }
    });
  }

  /// Tài xế gửi cập nhật vị trí GPS lên server qua kênh /app/driver/location-update
  void sendLocationUpdate(DriverLocationUpdatePayload data) {
    if (_client == null || !_isConnected) {
      debugPrint('[StompService] Chưa kết nối STOMP, bỏ qua cập nhật vị trí.');
      return;
    }
    _client!.send(
      destination: '/app/driver/location-update',
      body: jsonEncode(data.toJson()),
    );
  }

  /// Ngắt kết nối STOMP
  void disconnect() {
    for (final sub in _subscriptions) {
      sub.cancelled = true;
      sub.activeUnsub = null;
    }
    _subscriptions.clear();
    _client?.deactivate();
    _client = null;
    _isConnected = false;
    connectionStateNotifier.value = false;
    _retryCount = 0;
  }

  void dispose() {
    disconnect();
    connectionStateNotifier.dispose();
  }
}
