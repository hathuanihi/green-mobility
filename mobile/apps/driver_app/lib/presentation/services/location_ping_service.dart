import 'dart:async';
import 'package:flutter/foundation.dart';
import 'package:core_model/core_model.dart';
import '../../data/repositories/driver_repository.dart';

/// Dịch vụ trực tuyến của tài xế:
/// - KHÔNG tự động gửi / thay đổi tọa độ GPS (tọa độ được cập nhật thủ công qua Swagger).
/// - Chỉ lắng nghe cuốc xe điều phối mới (/driver/trips/dispatch/pending) và đọc lại tọa độ mới nhất từ server để hiển thị.
class LocationPingService {
  final DriverRepository driverRepository;
  Timer? _dispatchTimer;
  Timer? _locationReadTimer;
  bool _isRunning = false;
  bool _isShowingDispatchModal = false;

  final ValueNotifier<DriverLocationPingModel?> lastPingNotifier = ValueNotifier(null);
  final ValueNotifier<bool> isPingingNotifier = ValueNotifier(false);
  final ValueNotifier<DispatchNotificationModel?> incomingDispatchNotifier = ValueNotifier(null);

  LocationPingService({required this.driverRepository});

  bool get isRunning => _isRunning;
  DriverLocationPingModel? get lastPing => lastPingNotifier.value;

  void setDispatchModalShowing(bool isShowing) {
    _isShowingDispatchModal = isShowing;
  }

  void clearIncomingDispatch() {
    incomingDispatchNotifier.value = null;
  }

  void start() {
    if (_isRunning) return;
    _isRunning = true;
    isPingingNotifier.value = true;

    // Chỉ đọc tọa độ hiện tại từ server (nếu đã set bằng Swagger), KHÔNG gửi ping tự động
    _fetchLatestLocationReadOnly();
    _locationReadTimer = Timer.periodic(const Duration(seconds: 2), (_) {
      _fetchLatestLocationReadOnly();
    });

    // Kiểm tra yêu cầu điều phối cuốc xe mới mỗi 2 giây khi đang trực tuyến
    _dispatchTimer = Timer.periodic(const Duration(seconds: 2), (_) {
      _checkForDispatch();
    });
  }

  void stop() {
    _locationReadTimer?.cancel();
    _locationReadTimer = null;
    _dispatchTimer?.cancel();
    _dispatchTimer = null;
    _isRunning = false;
    isPingingNotifier.value = false;
    clearIncomingDispatch();
  }

  Future<void> _fetchLatestLocationReadOnly() async {
    if (!_isRunning) return;
    try {
      final latest = await driverRepository.getLatestLocation();
      if (_isRunning) {
        lastPingNotifier.value = latest;
      }
    } catch (_) {}
  }

  Future<void> _checkForDispatch() async {
    if (!_isRunning || _isShowingDispatchModal) return;
    try {
      final dispatch = await driverRepository.getPendingDispatch();
      if (dispatch != null && !_isShowingDispatchModal && _isRunning) {
        incomingDispatchNotifier.value = dispatch;
      }
    } catch (_) {
      // Ignore polling errors
    }
  }

  void dispose() {
    stop();
    lastPingNotifier.dispose();
    isPingingNotifier.dispose();
    incomingDispatchNotifier.dispose();
  }
}
