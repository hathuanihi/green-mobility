import 'dart:async';
import 'dart:math' as math;
import 'package:flutter/material.dart';
import 'package:flutter/services.dart';
import 'package:core_map/core_map.dart';
import 'package:core_model/core_model.dart';
import 'package:core_network/core_network.dart';
import 'package:core_ui/core_ui.dart';
import '../../../data/repositories/driver_repository.dart';
import 'cash_collected_dialog.dart';

class DriverActiveTripScreen extends StatefulWidget {
  final DriverTripModel initialTrip;
  final DriverRepository driverRepository;

  const DriverActiveTripScreen({
    super.key,
    required this.initialTrip,
    required this.driverRepository,
  });

  @override
  State<DriverActiveTripScreen> createState() => _DriverActiveTripScreenState();
}

class _DriverActiveTripScreenState extends State<DriverActiveTripScreen>
    with SingleTickerProviderStateMixin {
  late String _currentStatus;
  bool _isProcessing = false;
  bool _isTogglingSimulation = false;

  // Stomp & Real-time Services
  final StompService _stompService = StompService();
  void Function({Map<String, String>? unsubscribeHeaders})? _tripStatusUnsub;
  void Function({Map<String, String>? unsubscribeHeaders})? _simulationUnsub;
  void Function({Map<String, String>? unsubscribeHeaders})? _driverLocationUnsub;
  String? _subscribedDriverId;

  // Navigation & Routing State
  RoutingResultModel? _currentRouting;
  int _currentStepIndex = 0;
  String? _encodedPolyline;
  String? _vehicleType;

  // Coordinates & Smooth 60fps Lerp Interpolation (identical to Customer App)
  late AnimationController _markerAnimController;
  double _prevLat = 0.0;
  double _prevLng = 0.0;
  double _prevBearing = 0.0;
  double _targetLat = 0.0;
  double _targetLng = 0.0;
  double _targetBearing = 0.0;
  double? _driverLat;
  double? _driverLng;
  double _customerLat = 0.0;
  double _customerLng = 0.0;
  double _driverBearing = 0.0;
  int _remainingDistanceM = 0;
  int _etaSeconds = 0;

  // Backend Simulation State (1 min real = 1 sec demo, PAUSED by default)
  TripSimulationStatusModel? _simulation;
  bool _notifiedArrivedDest = false;
  Timer? _syncTimer;

  // Waiting Countdown (5 minutes = 300s)
  int _waitingCountdownSeconds = 300;
  Timer? _countdownTimer;

  @override
  void initState() {
    super.initState();
    _currentStatus = widget.initialTrip.status;

    _customerLat = widget.initialTrip.pickupLat;
    _customerLng = widget.initialTrip.pickupLng;
    _prevLat = widget.initialTrip.pickupLat;
    _prevLng = widget.initialTrip.pickupLng;
    _targetLat = _prevLat;
    _targetLng = _prevLng;

    _markerAnimController = AnimationController(
      vsync: this,
      duration: const Duration(milliseconds: 450),
    )..addListener(_onMarkerAnimTick);

    _initializeRealtimeAndTrip();
  }

  void _onMarkerAnimTick() {
    final t = _markerAnimController.value;
    setState(() {
      _driverLat = _prevLat + (_targetLat - _prevLat) * t;
      _driverLng = _prevLng + (_targetLng - _prevLng) * t;
      _driverBearing = (_prevBearing + (_targetBearing - _prevBearing) * t + 360) % 360;
      if (_currentStatus == TripStatus.inTrip && _driverLat != null && _driverLng != null) {
        _customerLat = _driverLat!;
        _customerLng = _driverLng!;
      }
    });
  }

  void _animateDriverMarker(double targetLat, double targetLng, double? providedBearing) {
    if (_driverLat == null || _driverLng == null) {
      _driverLat = targetLat;
      _driverLng = targetLng;
      _prevLat = targetLat;
      _prevLng = targetLng;
      _targetLat = targetLat;
      _targetLng = targetLng;
      if (providedBearing != null) _driverBearing = providedBearing;
      return;
    }

    if ((targetLat - _targetLat).abs() < 1e-6 && (targetLng - _targetLng).abs() < 1e-6) {
      return;
    }

    double nextBearing = providedBearing ?? _driverBearing;
    final dLat = targetLat - _driverLat!;
    final dLng = targetLng - _driverLng!;
    if (providedBearing == null && (dLat.abs() > 1e-6 || dLng.abs() > 1e-6)) {
      nextBearing = (math.atan2(dLng, dLat) * 180 / math.pi + 360) % 360;
    }

    // Nội suy góc xoay theo cung ngắn nhất (tránh xoay ngược 359° -> 1°)
    double deltaBearing = ((nextBearing - _driverBearing + 540) % 360) - 180;

    _prevLat = _driverLat!;
    _prevLng = _driverLng!;
    _prevBearing = _driverBearing;
    _targetLat = targetLat;
    _targetLng = targetLng;
    _targetBearing = _driverBearing + deltaBearing;

    _markerAnimController.forward(from: 0.0);
  }

  void _ensureDriverLocationSubscribed(String? driverId) {
    if (driverId == null || driverId.isEmpty || _subscribedDriverId == driverId) return;
    _driverLocationUnsub?.call();
    _subscribedDriverId = driverId;
    _driverLocationUnsub = _stompService.subscribeDriverLocation(
      driverId,
      _onDriverLocationUpdate,
    );
  }

  void _onDriverLocationUpdate(DriverLocationModel loc) {
    if (!mounted) return;
    _animateDriverMarker(loc.lat, loc.lng, loc.bearing);
    if (loc.etaSeconds != null) _etaSeconds = loc.etaSeconds!;
    if (loc.distanceRemainingM != null) _remainingDistanceM = loc.distanceRemainingM!;
    setState(() {});
  }

  Future<void> _initializeRealtimeAndTrip() async {
    setState(() => _isProcessing = true);

    try {
      // 0. Lấy loại phương tiện thực tế của tài xế (xe máy điện vs ô tô điện) để hiển thị đúng icon trên bản đồ
      try {
        final profile = await widget.driverRepository.getProfile();
        if (mounted && profile.vehicle != null) {
          _vehicleType = profile.vehicle!.vehicleType;
        }
      } catch (_) {}

      // 1. Connect WebSocket STOMP with JWT token
      final token = await widget.driverRepository.driverApi.apiClient.tokenStorage.getToken();
      if (token != null && token.isNotEmpty) {
        final wsUrl = ApiClient.defaultWsUrl;
        _stompService.connect(wsUrl, token);

        _tripStatusUnsub = _stompService.subscribeTripStatus(
          widget.initialTrip.tripId,
          _onServerTripStatusUpdate,
        );
        _simulationUnsub = _stompService.subscribeTripSimulation(
          widget.initialTrip.tripId,
          _onSimulationUpdate,
        );
      }

      // 2. Chỉ gọi startArriving API khi cuốc đang ở MATCHED
      if (_currentStatus == TripStatus.matched) {
        _currentStatus = TripStatus.driverArriving;
        final arrivingData = await widget.driverRepository.startArriving(widget.initialTrip.tripId);
        if (arrivingData.routing != null) {
          _currentRouting = arrivingData.routing;
          _encodedPolyline = arrivingData.routing!.polyline;
          _remainingDistanceM = arrivingData.routing!.distanceM;
          _etaSeconds = arrivingData.routing!.durationS;
        }
      } else if (_currentStatus == TripStatus.arrived) {
        _startWaitingCountdown();
      }

      // 3. Đồng bộ tọa độ & trạng thái mô phỏng từ Backend (KHÔNG tự gửi GPS)
      await _syncFromBackend(includeTracking: true);
      _startSyncTimer();
    } catch (e) {
      debugPrint('[DriverActiveTrip] Init warning: $e');
    } finally {
      if (mounted) {
        setState(() => _isProcessing = false);
      }
    }
  }

  void _startSyncTimer() {
    _syncTimer?.cancel();
    _syncTimer = Timer.periodic(const Duration(seconds: 1), (_) {
      if (!mounted) return;
      if (_currentStatus == TripStatus.completed || _currentStatus == TripStatus.cancelled) {
        _syncTimer?.cancel();
        return;
      }
      _syncFromBackend(includeTracking: false);
    });
  }

  void _stopSyncTimer() {
    _syncTimer?.cancel();
    _syncTimer = null;
  }

  Future<void> _syncFromBackend({bool includeTracking = false}) async {
    if (includeTracking) {
      try {
        final tracking = await widget.driverRepository.getTripTracking(widget.initialTrip.tripId);
        if (!mounted) return;
        _ensureDriverLocationSubscribed(tracking.driver?.driverId);
        if (tracking.tracking?.routePolyline != null && tracking.tracking!.routePolyline!.isNotEmpty) {
          _encodedPolyline = tracking.tracking!.routePolyline;
        }
        if (tracking.tracking?.driverLat != null && tracking.tracking?.driverLng != null) {
          _animateDriverMarker(
            tracking.tracking!.driverLat!,
            tracking.tracking!.driverLng!,
            tracking.tracking?.bearing,
          );
        }
        if (tracking.tracking?.distanceRemainingM != null) {
          _remainingDistanceM = tracking.tracking!.distanceRemainingM!;
        }
        if (tracking.tracking?.etaSeconds != null) {
          _etaSeconds = tracking.tracking!.etaSeconds!;
        }
      } catch (_) {}
    }

    try {
      final sim = await widget.driverRepository.getTripSimulation(widget.initialTrip.tripId);
      if (!mounted) return;
      _applySimulationSnapshot(sim);
    } catch (_) {}
  }

  void _onSimulationUpdate(TripSimulationStatusModel sim) {
    if (!mounted) return;
    _applySimulationSnapshot(sim);
  }

  void _applySimulationSnapshot(TripSimulationStatusModel sim) {
    if (sim.driverLat != null && sim.driverLng != null) {
      _animateDriverMarker(sim.driverLat!, sim.driverLng!, null);
    }

    setState(() {
      _simulation = sim;
      if (sim.routePolyline != null && sim.routePolyline!.isNotEmpty) {
        _encodedPolyline = sim.routePolyline;
      }
      if (sim.customerLat != null && sim.customerLng != null && _currentStatus != TripStatus.inTrip) {
        _customerLat = sim.customerLat!;
        _customerLng = sim.customerLng!;
      } else if (_currentStatus != TripStatus.inTrip) {
        _customerLat = widget.initialTrip.pickupLat;
        _customerLng = widget.initialTrip.pickupLng;
      }
      if (sim.status != 'IDLE') {
        _remainingDistanceM = sim.remainingDistanceM;
        _etaSeconds = sim.remainingEtaSeconds;
      }
    });

    if (sim.hasArrivedDestination && !_notifiedArrivedDest) {
      _notifiedArrivedDest = true;
      HapticFeedback.heavyImpact();
      final msg = _currentStatus == TripStatus.inTrip
          ? 'Đã tới điểm trả khách! Bấm "Hoàn thành chuyến đi" để kết thúc.'
          : 'Đã tới điểm đón khách! Bấm "Đã đến điểm đón" để xác nhận.';
      ScaffoldMessenger.of(context).showSnackBar(
        SnackBar(
          content: Text(msg),
          backgroundColor: GreenColors.primaryEmerald,
        ),
      );
    }
  }

  Future<void> _handleToggleSimulation() async {
    if (_isTogglingSimulation) return;
    setState(() => _isTogglingSimulation = true);
    try {
      final sim = await widget.driverRepository.toggleTripSimulation(widget.initialTrip.tripId);
      if (!mounted) return;
      _applySimulationSnapshot(sim);
    } catch (e) {
      _showErrorSnackBar('Lỗi điều khiển mô phỏng: $e');
    } finally {
      if (mounted) setState(() => _isTogglingSimulation = false);
    }
  }

  void _onServerTripStatusUpdate(TripStatusUpdateModel event) {
    if (!mounted) return;
    debugPrint('[DriverActiveTrip] Server status broadcast: ${event.status}');

    if (event.status == TripStatus.cancelled) {
      _handleTripCancelledByCustomer(event.message ?? 'Khách hàng đã hủy chuyến');
    }
  }

  void _handleTripCancelledByCustomer(String message) {
    _stopSyncTimer();
    _countdownTimer?.cancel();
    showDialog(
      context: context,
      barrierDismissible: false,
      builder: (ctx) => AlertDialog(
        backgroundColor: GreenColors.surfaceDark,
        title: const Row(
          children: [
            Icon(Icons.cancel_outlined, color: GreenColors.errorRed),
            SizedBox(width: 8),
            Text('Chuyến đi đã bị hủy', style: TextStyle(color: Colors.white, fontSize: 16)),
          ],
        ),
        content: Text(
          message,
          style: const TextStyle(color: Colors.white70, fontSize: 14),
        ),
        actions: [
          ElevatedButton(
            onPressed: () {
              Navigator.of(ctx).pop();
              Navigator.of(context).pop();
            },
            style: ElevatedButton.styleFrom(backgroundColor: GreenColors.primaryEmerald),
            child: const Text('ĐÓNG', style: TextStyle(color: GreenColors.backgroundDark)),
          ),
        ],
      ),
    );
  }

  void _startWaitingCountdown() {
    _waitingCountdownSeconds = 300;
    _countdownTimer?.cancel();
    _countdownTimer = Timer.periodic(const Duration(seconds: 1), (timer) {
      if (!mounted) return;
      setState(() {
        if (_waitingCountdownSeconds > 0) {
          _waitingCountdownSeconds--;
        } else {
          timer.cancel();
        }
      });
    });
  }

  // --- ACTIONS ---

  Future<void> _handleArrivedAtPickup() async {
    setState(() => _isProcessing = true);
    try {
      final res = await widget.driverRepository.arriveAtPickup(widget.initialTrip.tripId);
      setState(() {
        _currentStatus = TripStatus.arrived;
        _driverLat = widget.initialTrip.pickupLat;
        _driverLng = widget.initialTrip.pickupLng;
        _customerLat = widget.initialTrip.pickupLat;
        _customerLng = widget.initialTrip.pickupLng;
        _remainingDistanceM = 0;
        _etaSeconds = 0;
        _simulation = null;
        _notifiedArrivedDest = false;
        _startWaitingCountdown();
      });
      ScaffoldMessenger.of(context).showSnackBar(
        SnackBar(
          content: Text('Đã đến điểm đón! Đang đếm ngược chờ ${res.customerName.isNotEmpty ? res.customerName : "khách"}.'),
          backgroundColor: GreenColors.primaryEmerald,
        ),
      );
    } catch (e) {
      _showErrorSnackBar('Lỗi xác nhận đã đến: $e');
    } finally {
      if (mounted) setState(() => _isProcessing = false);
    }
  }

  Future<void> _handleStartTrip() async {
    setState(() => _isProcessing = true);
    _countdownTimer?.cancel();

    try {
      final res = await widget.driverRepository.startTrip(widget.initialTrip.tripId);
      setState(() {
        _currentStatus = TripStatus.inTrip;
        _notifiedArrivedDest = false;
        _driverLat = widget.initialTrip.pickupLat;
        _driverLng = widget.initialTrip.pickupLng;
        _customerLat = widget.initialTrip.pickupLat;
        _customerLng = widget.initialTrip.pickupLng;
        if (res.routing != null) {
          _currentRouting = res.routing;
          _encodedPolyline = res.routing!.polyline;
          _remainingDistanceM = res.routing!.distanceM;
          _etaSeconds = res.routing!.durationS;
          _currentStepIndex = 0;
        }
      });
      await _syncFromBackend(includeTracking: true);
      HapticFeedback.mediumImpact();
      ScaffoldMessenger.of(context).showSnackBar(
        const SnackBar(
          content: Text('Đã đón khách! Bấm "Chạy mô phỏng" (1 phút = 1 giây) để bắt đầu di chuyển tới điểm trả.'),
          backgroundColor: GreenColors.primaryDark,
        ),
      );
    } catch (e) {
      _showErrorSnackBar('Lỗi bắt đầu chuyến: $e');
    } finally {
      if (mounted) setState(() => _isProcessing = false);
    }
  }

  Future<void> _handleCompleteTrip() async {
    setState(() => _isProcessing = true);
    _stopSyncTimer();

    try {
      final summary = await widget.driverRepository.completeTrip(widget.initialTrip.tripId);
      setState(() {
        _currentStatus = TripStatus.completed;
      });
      _stompService.disconnect();
      HapticFeedback.heavyImpact();
      final finalAmount = summary.tripSummary?.finalAmountVnd ??
          summary.driverEarnings?.grossAmountVnd ??
          widget.initialTrip.netIncomeVnd;
      final isCash = (summary.tripSummary?.paymentMethod ?? 'CASH').toUpperCase() == 'CASH' && finalAmount > 0;
      if (isCash && mounted) {
        final paymentApi = PaymentApi(apiClient: widget.driverRepository.driverApi.apiClient);
        await CashCollectedDialog.show(
          context,
          tripId: widget.initialTrip.tripId,
          amountVnd: finalAmount.round(),
          customerName: summary.tripSummary?.customerName ?? 'Khách hàng',
          paymentApi: paymentApi,
          onConfirmed: () => _showCompletionDialog(summary),
        );
      } else {
        _showCompletionDialog(summary);
      }
    } catch (e) {
      _showErrorSnackBar('Lỗi hoàn thành chuyến: $e');
    } finally {
      if (mounted) setState(() => _isProcessing = false);
    }
  }

  Future<void> _handleCancelTrip() async {
    final confirmed = await showDialog<bool>(
      context: context,
      builder: (ctx) => AlertDialog(
        backgroundColor: GreenColors.surfaceDark,
        title: const Text('Xác nhận hủy cuốc xe', style: TextStyle(color: Colors.white, fontSize: 16)),
        content: const Text(
          'Khách hàng không xuất hiện sau 5 phút chờ đợi. Bạn có muốn hủy cuốc xe này không?',
          style: TextStyle(color: Colors.white70, fontSize: 13),
        ),
        actions: [
          TextButton(
            onPressed: () => Navigator.of(ctx).pop(false),
            child: const Text('QUAY LẠI', style: TextStyle(color: Colors.white60)),
          ),
          ElevatedButton(
            onPressed: () => Navigator.of(ctx).pop(true),
            style: ElevatedButton.styleFrom(backgroundColor: GreenColors.errorRed),
            child: const Text('HỦY CUỐC', style: TextStyle(color: Colors.white)),
          ),
        ],
      ),
    );

    if (confirmed == true) {
      setState(() => _isProcessing = true);
      try {
        await widget.driverRepository.cancelTrip(widget.initialTrip.tripId, reason: 'Khách không đến điểm đón');
        _stopSyncTimer();
        _stompService.disconnect();
        if (mounted) {
          Navigator.of(context).pop();
        }
      } catch (e) {
        _showErrorSnackBar('Lỗi hủy cuốc: $e');
      } finally {
        if (mounted) setState(() => _isProcessing = false);
      }
    }
  }

  void _showErrorSnackBar(String message) {
    if (!mounted) return;
    ScaffoldMessenger.of(context).showSnackBar(
      SnackBar(
        content: Text(message),
        backgroundColor: GreenColors.errorRed,
      ),
    );
  }

  void _showCompletionDialog(TripCompleteSummaryModel summary) {
    final earnings = summary.driverEarnings?.netEarningsVnd ?? widget.initialTrip.netIncomeVnd;
    final co2 = summary.co2SavedGrams > 0 ? summary.co2SavedGrams : widget.initialTrip.co2SavedGrams;
    final distanceKm = summary.actualDistanceM > 0
        ? (summary.actualDistanceM / 1000.0).toStringAsFixed(1)
        : widget.initialTrip.estimatedDistanceKm.toStringAsFixed(1);
    final durationMins = summary.actualDurationS > 0
        ? (summary.actualDurationS / 60).round()
        : 25;

    showDialog(
      context: context,
      barrierDismissible: false,
      builder: (ctx) => AlertDialog(
        backgroundColor: GreenColors.surfaceDark,
        shape: RoundedRectangleBorder(borderRadius: BorderRadius.circular(24)),
        content: Column(
          mainAxisSize: MainAxisSize.min,
          children: [
            Container(
              width: 68,
              height: 68,
              decoration: BoxDecoration(
                color: GreenColors.primaryEmerald.withValues(alpha: 0.15),
                shape: BoxShape.circle,
              ),
              child: const Icon(Icons.check_circle, color: GreenColors.primaryEmerald, size: 48),
            ),
            const SizedBox(height: 16),
            const Text(
              'CHUYẾN ĐI HOÀN TẤT! 🎉',
              style: TextStyle(fontSize: 18, fontWeight: FontWeight.bold, color: Colors.white),
            ),
            const SizedBox(height: 6),
            const Text(
              'Cảm ơn bạn đã đồng hành cùng giao thông xanh!',
              textAlign: TextAlign.center,
              style: TextStyle(fontSize: 12, color: Colors.white70),
            ),
            const SizedBox(height: 18),
            Container(
              padding: const EdgeInsets.all(16),
              decoration: BoxDecoration(
                color: GreenColors.cardDark,
                borderRadius: BorderRadius.circular(16),
                border: Border.all(color: GreenColors.cardBorder),
              ),
              child: Column(
                children: [
                  Row(
                    mainAxisAlignment: MainAxisAlignment.spaceBetween,
                    children: [
                      const Text('Thu nhập thực nhận:', style: TextStyle(color: Colors.white70, fontSize: 13)),
                      Text(
                        '+${GreenFormatters.currencyVnd(earnings)}',
                        style: const TextStyle(fontWeight: FontWeight.bold, color: GreenColors.primaryEmerald, fontSize: 16),
                      ),
                    ],
                  ),
                  const Divider(height: 18, color: Colors.white10),
                  Row(
                    mainAxisAlignment: MainAxisAlignment.spaceBetween,
                    children: [
                      const Text('Quãng đường & Thời gian:', style: TextStyle(color: Colors.white70, fontSize: 13)),
                      Text(
                        '$distanceKm km • $durationMins phút',
                        style: const TextStyle(fontWeight: FontWeight.bold, color: Colors.white, fontSize: 13),
                      ),
                    ],
                  ),
                  const Divider(height: 18, color: Colors.white10),
                  Row(
                    mainAxisAlignment: MainAxisAlignment.spaceBetween,
                    children: [
                      const Text('Giảm phát thải CO2:', style: TextStyle(color: Colors.white70, fontSize: 13)),
                      Text(
                        '🌱 +${co2.round()}g',
                        style: const TextStyle(fontWeight: FontWeight.bold, color: GreenColors.electricCyan, fontSize: 14),
                      ),
                    ],
                  ),
                ],
              ),
            ),
            const SizedBox(height: 22),
            ElevatedButton(
              onPressed: () {
                Navigator.of(ctx).pop();
                Navigator.of(context).pop();
              },
              style: ElevatedButton.styleFrom(
                backgroundColor: GreenColors.primaryEmerald,
                foregroundColor: GreenColors.backgroundDark,
                minimumSize: const Size.fromHeight(48),
                shape: RoundedRectangleBorder(borderRadius: BorderRadius.circular(14)),
              ),
              child: const Text('TIẾP TỤC NHẬN CUỐC', style: TextStyle(fontWeight: FontWeight.bold)),
            ),
          ],
        ),
      ),
    );
  }

  @override
  void dispose() {
    _syncTimer?.cancel();
    _countdownTimer?.cancel();
    _markerAnimController.dispose();
    _tripStatusUnsub?.call();
    _simulationUnsub?.call();
    _driverLocationUnsub?.call();
    _stompService.dispose();
    super.dispose();
  }

  @override
  Widget build(BuildContext context) {
    final trip = widget.initialTrip;

    return Scaffold(
      appBar: AppBar(
        title: Text('Cuốc #${trip.tripCode.isNotEmpty ? trip.tripCode : trip.tripId.substring(0, 8).toUpperCase()}'),
        backgroundColor: GreenColors.backgroundDark,
        elevation: 0,
        actions: [
          Padding(
            padding: const EdgeInsets.only(right: 16.0),
            child: Center(
              child: Container(
                padding: const EdgeInsets.symmetric(horizontal: 10, vertical: 4),
                decoration: BoxDecoration(
                  color: GreenColors.primaryDark.withValues(alpha: 0.3),
                  borderRadius: BorderRadius.circular(12),
                  border: Border.all(color: GreenColors.primaryEmerald),
                ),
                child: Text(
                  TripStatus.getLabel(_currentStatus),
                  style: const TextStyle(fontSize: 11, fontWeight: FontWeight.bold, color: GreenColors.primaryEmerald),
                ),
              ),
            ),
          ),
        ],
      ),
      body: SafeArea(
        child: SingleChildScrollView(
          padding: const EdgeInsets.all(16.0),
          child: Column(
            crossAxisAlignment: CrossAxisAlignment.stretch,
            children: [
              // 1. Turn-by-Turn Navigation Instruction Header
              _buildTurnByTurnHeader(),
              const SizedBox(height: 12),

              // 2. Grab / Xanh SM Live Street Map with Real-time Driver Tracking
              GoongRouteMapView(
                pickupLat: trip.pickupLat,
                pickupLng: trip.pickupLng,
                pickupTitle: trip.pickupAddress,
                dropoffLat: trip.dropoffLat,
                dropoffLng: trip.dropoffLng,
                dropoffTitle: trip.dropoffAddress,
                driverLat: _driverLat,
                driverLng: _driverLng,
                driverBearing: _driverBearing,
                customerLat: _customerLat,
                customerLng: _customerLng,
                tripPhase: _currentStatus,
                vehicleType: _vehicleType,
                isSimulationRunning: _simulation?.isRunning ?? false,
                encodedPolyline: _encodedPolyline,
                distanceText: '${(_remainingDistanceM / 1000).toStringAsFixed(2)} km',
                durationText: _etaSeconds == 0 ? '0 phút' : '${math.max((_etaSeconds / 60).ceil(), 1)} phút',
                height: 295,
              ),
              const SizedBox(height: 14),

              // 2.5. Interactive Simulation Control Card (1 min = 1 sec)
              if (_currentStatus == TripStatus.matched ||
                  _currentStatus == TripStatus.driverArriving ||
                  _currentStatus == TripStatus.inTrip) ...[
                _buildSimulationControlCard(),
                const SizedBox(height: 14),
              ],

              // 3. Customer Profile Card
              _buildCustomerCard(trip),
              const SizedBox(height: 14),

              // 4. Waiting Countdown Timer (When ARRIVED)
              if (_currentStatus == TripStatus.arrived) ...[
                _buildWaitingCountdownCard(),
                const SizedBox(height: 14),
              ],

              // 5. Trip Route & Eco Metrics
              _buildTripMetricsCard(trip),
              const SizedBox(height: 20),

              // 6. Action Button / Swipe-to-Action based on phase
              _buildPhaseActionControls(),
            ],
          ),
        ),
      ),
    );
  }

  Widget _buildTurnByTurnHeader() {
    String instruction = 'Di chuyển đón khách theo định vị';
    IconData maneuverIcon = Icons.navigation;

    if (_currentRouting != null && _currentRouting!.steps.isNotEmpty) {
      final step = _currentRouting!.steps[_currentStepIndex.clamp(0, _currentRouting!.steps.length - 1)];
      instruction = step.instruction;
      final man = step.maneuver?.toLowerCase() ?? '';
      if (man.contains('left')) {
        maneuverIcon = Icons.turn_left_rounded;
      } else if (man.contains('right')) {
        maneuverIcon = Icons.turn_right_rounded;
      } else if (man.contains('u-turn')) {
        maneuverIcon = Icons.u_turn_left_rounded;
      } else {
        maneuverIcon = Icons.straight_rounded;
      }
    } else if (_currentStatus == TripStatus.inTrip) {
      instruction = 'Đang dẫn đường tới điểm trả khách';
    }

    return Container(
      padding: const EdgeInsets.symmetric(horizontal: 14, vertical: 12),
      decoration: BoxDecoration(
        color: GreenColors.surfaceDark,
        borderRadius: BorderRadius.circular(16),
        border: Border.all(color: GreenColors.primaryEmerald.withValues(alpha: 0.3)),
      ),
      child: Row(
        children: [
          Container(
            padding: const EdgeInsets.all(8),
            decoration: BoxDecoration(
              color: GreenColors.primaryEmerald.withValues(alpha: 0.15),
              borderRadius: BorderRadius.circular(10),
            ),
            child: Icon(maneuverIcon, color: GreenColors.primaryEmerald, size: 24),
          ),
          const SizedBox(width: 12),
          Expanded(
            child: Column(
              crossAxisAlignment: CrossAxisAlignment.start,
              children: [
                Text(
                  instruction,
                  maxLines: 2,
                  overflow: TextOverflow.ellipsis,
                  style: const TextStyle(fontSize: 13, fontWeight: FontWeight.bold, color: Colors.white),
                ),
                const SizedBox(height: 2),
                Text(
                  'Cách ${_remainingDistanceM}m • ETA: ${math.max((_etaSeconds / 60).round(), 1)} phút',
                  style: const TextStyle(fontSize: 11, color: GreenColors.electricCyan),
                ),
              ],
            ),
          ),
        ],
      ),
    );
  }

  Widget _buildSimulationControlCard() {
    final sim = _simulation;
    final isRunning = sim?.isRunning ?? false;
    final hasArrived = sim?.hasArrivedDestination ?? false;
    final progress = (sim?.progress ?? 0.0).clamp(0.0, 1.0);
    final isLeg2 = _currentStatus == TripStatus.inTrip;

    return Container(
      padding: const EdgeInsets.all(14),
      decoration: BoxDecoration(
        color: GreenColors.surfaceDark,
        borderRadius: BorderRadius.circular(18),
        border: Border.all(
          color: isRunning
              ? GreenColors.accentGold.withValues(alpha: 0.7)
              : GreenColors.primaryEmerald.withValues(alpha: 0.45),
          width: 1.3,
        ),
      ),
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.stretch,
        children: [
          Row(
            children: [
              Icon(
                isRunning
                    ? Icons.directions_car_rounded
                    : (hasArrived ? Icons.flag_circle_rounded : Icons.pause_circle_outline_rounded),
                color: isRunning ? GreenColors.accentGold : GreenColors.primaryEmerald,
                size: 20,
              ),
              const SizedBox(width: 8),
              Expanded(
                child: Text(
                  isLeg2
                      ? 'MÔ PHỎNG CHỞ KHÁCH (1 phút = 1 giây)'
                      : 'MÔ PHỎNG ĐÓN KHÁCH (1 phút = 1 giây)',
                  style: const TextStyle(
                    fontSize: 11,
                    fontWeight: FontWeight.bold,
                    color: Colors.white,
                    letterSpacing: 0.3,
                  ),
                ),
              ),
              Text(
                '${(progress * 100).round()}%',
                style: const TextStyle(
                  fontSize: 12,
                  fontWeight: FontWeight.bold,
                  color: GreenColors.primaryEmerald,
                ),
              ),
            ],
          ),
          const SizedBox(height: 8),
          ClipRRect(
            borderRadius: BorderRadius.circular(6),
            child: LinearProgressIndicator(
              value: progress,
              minHeight: 6,
              backgroundColor: Colors.white12,
              valueColor: AlwaysStoppedAnimation<Color>(
                isRunning ? GreenColors.accentGold : GreenColors.primaryEmerald,
              ),
            ),
          ),
          const SizedBox(height: 8),
          Row(
            mainAxisAlignment: MainAxisAlignment.spaceBetween,
            children: [
              Expanded(
                child: Text(
                  'Tài xế: ${_driverLat != null && _driverLng != null ? "${_driverLat!.toStringAsFixed(5)}, ${_driverLng!.toStringAsFixed(5)}" : "Đang định vị..."}',
                  style: const TextStyle(fontSize: 11, color: Colors.white70),
                  overflow: TextOverflow.ellipsis,
                ),
              ),
              if (sim != null && sim.totalDemoSeconds > 0)
                Text(
                  '${sim.elapsedDemoSeconds.toStringAsFixed(1)}s / ${sim.totalDemoSeconds.toStringAsFixed(1)}s',
                  style: const TextStyle(fontSize: 11, color: GreenColors.electricCyan, fontWeight: FontWeight.w600),
                ),
            ],
          ),
          const SizedBox(height: 2),
          Text(
            'Hành khách (${isLeg2 ? "đang trên xe" : "tại điểm đón"}): ${_customerLat.toStringAsFixed(5)}, ${_customerLng.toStringAsFixed(5)}',
            style: const TextStyle(fontSize: 11, color: Colors.white54),
            overflow: TextOverflow.ellipsis,
          ),
          const SizedBox(height: 10),
          if (hasArrived)
            Container(
              padding: const EdgeInsets.symmetric(vertical: 10, horizontal: 12),
              decoration: BoxDecoration(
                color: GreenColors.primaryEmerald.withValues(alpha: 0.15),
                borderRadius: BorderRadius.circular(12),
                border: Border.all(color: GreenColors.primaryEmerald.withValues(alpha: 0.4)),
              ),
              child: Row(
                mainAxisAlignment: MainAxisAlignment.center,
                children: [
                  const Icon(Icons.check_circle, color: GreenColors.primaryEmerald, size: 18),
                  const SizedBox(width: 8),
                  Flexible(
                    child: Text(
                      isLeg2
                          ? 'Đã tới điểm trả — hãy bấm Hoàn thành bên dưới'
                          : 'Đã tới điểm đón — hãy bấm Đã đến điểm đón bên dưới',
                      style: const TextStyle(fontSize: 12, fontWeight: FontWeight.bold, color: GreenColors.primaryEmerald),
                    ),
                  ),
                ],
              ),
            )
          else
            ElevatedButton.icon(
              onPressed: _isTogglingSimulation ? null : _handleToggleSimulation,
              icon: Icon(
                isRunning ? Icons.pause_rounded : Icons.play_arrow_rounded,
                color: GreenColors.backgroundDark,
              ),
              label: Text(
                isRunning
                    ? 'TẠM DỪNG MÔ PHỎNG'
                    : (progress > 0 ? 'TIẾP TỤC MÔ PHỎNG' : 'CHẠY MÔ PHỎNG DI CHUYỂN'),
                style: const TextStyle(
                  fontWeight: FontWeight.bold,
                  fontSize: 13,
                  color: GreenColors.backgroundDark,
                ),
              ),
              style: ElevatedButton.styleFrom(
                backgroundColor: isRunning ? GreenColors.accentGold : GreenColors.primaryEmerald,
                padding: const EdgeInsets.symmetric(vertical: 12),
                shape: RoundedRectangleBorder(borderRadius: BorderRadius.circular(12)),
              ),
            ),
        ],
      ),
    );
  }

  Widget _buildCustomerCard(DriverTripModel trip) {
    return Container(
      padding: const EdgeInsets.all(14),
      decoration: BoxDecoration(
        color: GreenColors.surfaceDark,
        borderRadius: BorderRadius.circular(18),
        border: Border.all(color: GreenColors.cardBorder),
      ),
      child: Row(
        children: [
          CircleAvatar(
            radius: 24,
            backgroundColor: GreenColors.electricCyan.withValues(alpha: 0.2),
            child: Text(
              trip.customerName.isNotEmpty ? trip.customerName[0].toUpperCase() : 'K',
              style: const TextStyle(fontSize: 18, fontWeight: FontWeight.bold, color: GreenColors.electricCyan),
            ),
          ),
          const SizedBox(width: 12),
          Expanded(
            child: Column(
              crossAxisAlignment: CrossAxisAlignment.start,
              children: [
                Text(
                  trip.customerName.isNotEmpty ? trip.customerName : 'Khách hàng Green Mobility',
                  style: const TextStyle(fontSize: 15, fontWeight: FontWeight.bold, color: Colors.white),
                ),
                const SizedBox(height: 2),
                Text(
                  trip.customerPhone.isNotEmpty ? trip.customerPhone : '090 ••• ••••',
                  style: const TextStyle(fontSize: 12, color: GreenColors.textSecondary),
                ),
              ],
            ),
          ),
          IconButton(
            icon: const Icon(Icons.phone, color: GreenColors.primaryEmerald),
            onPressed: () {
              ScaffoldMessenger.of(context).showSnackBar(
                SnackBar(
                  content: Text('Đang gọi cho khách hàng: ${trip.customerPhone}'),
                  backgroundColor: GreenColors.primaryDark,
                ),
              );
            },
          ),
          IconButton(
            icon: const Icon(Icons.chat_bubble_outline, color: GreenColors.electricCyan),
            onPressed: () {
              ScaffoldMessenger.of(context).showSnackBar(
                const SnackBar(content: Text('Đang mở hộp thoại tin nhắn với hành khách...')),
              );
            },
          ),
        ],
      ),
    );
  }

  Widget _buildWaitingCountdownCard() {
    final mins = (_waitingCountdownSeconds ~/ 60).toString().padLeft(2, '0');
    final secs = (_waitingCountdownSeconds % 60).toString().padLeft(2, '0');
    final isExpired = _waitingCountdownSeconds <= 0;

    return Container(
      padding: const EdgeInsets.symmetric(horizontal: 16, vertical: 12),
      decoration: BoxDecoration(
        color: isExpired
            ? GreenColors.errorRed.withValues(alpha: 0.15)
            : GreenColors.warningAmber.withValues(alpha: 0.15),
        borderRadius: BorderRadius.circular(16),
        border: Border.all(
          color: isExpired ? GreenColors.errorRed : GreenColors.warningAmber,
          width: 1.2,
        ),
      ),
      child: Row(
        children: [
          Icon(
            isExpired ? Icons.timer_off : Icons.timer,
            color: isExpired ? GreenColors.errorRed : GreenColors.warningAmber,
            size: 26,
          ),
          const SizedBox(width: 12),
          Expanded(
            child: Column(
              crossAxisAlignment: CrossAxisAlignment.start,
              children: [
                Text(
                  isExpired ? 'ĐÃ HẾT 5 PHÚT CHỜ' : 'THỜI GIAN CHỜ KHÁCH HÀNG',
                  style: TextStyle(
                    fontSize: 11,
                    fontWeight: FontWeight.bold,
                    color: isExpired ? GreenColors.errorRed : GreenColors.warningAmber,
                  ),
                ),
                Text(
                  isExpired ? 'Bạn có thể bấm hủy cuốc xe nếu khách không đến' : 'Quy định chờ miễn phí tối đa 5 phút',
                  style: const TextStyle(fontSize: 11, color: Colors.white70),
                ),
              ],
            ),
          ),
          Text(
            '$mins:$secs',
            style: TextStyle(
              fontSize: 20,
              fontWeight: FontWeight.w900,
              fontFamily: 'monospace',
              color: isExpired ? GreenColors.errorRed : Colors.white,
            ),
          ),
        ],
      ),
    );
  }

  Widget _buildTripMetricsCard(DriverTripModel trip) {
    return Container(
      padding: const EdgeInsets.all(14),
      decoration: BoxDecoration(
        gradient: const LinearGradient(
          colors: [Color(0xFF064E3B), Color(0xFF047857)],
          begin: Alignment.topLeft,
          end: Alignment.bottomRight,
        ),
        borderRadius: BorderRadius.circular(18),
      ),
      child: Row(
        mainAxisAlignment: MainAxisAlignment.spaceAround,
        children: [
          Column(
            children: [
              const Text('THU NHẬP DỰ KIẾN', style: TextStyle(fontSize: 10, color: Color(0xFFA7F3D0))),
              const SizedBox(height: 4),
              Text(
                '+${GreenFormatters.currencyVnd(trip.netIncomeVnd)}',
                style: const TextStyle(fontSize: 18, fontWeight: FontWeight.w900, color: Colors.white),
              ),
            ],
          ),
          Container(height: 32, width: 1, color: Colors.white24),
          Column(
            children: [
              const Text('GIẢM PHÁT THẢI CO2', style: TextStyle(fontSize: 10, color: Color(0xFFA7F3D0))),
              const SizedBox(height: 4),
              Row(
                children: [
                  const Icon(Icons.eco, color: Colors.white, size: 16),
                  const SizedBox(width: 4),
                  Text(
                    '+${trip.co2SavedGrams.round()}g',
                    style: const TextStyle(fontSize: 18, fontWeight: FontWeight.w900, color: Colors.white),
                  ),
                ],
              ),
            ],
          ),
        ],
      ),
    );
  }

  Widget _buildPhaseActionControls() {
    if (_currentStatus == TripStatus.driverArriving || _currentStatus == TripStatus.matched) {
      return Column(
        children: [
          ElevatedButton.icon(
            onPressed: _isProcessing ? null : _handleArrivedAtPickup,
            icon: _isProcessing
                ? const SizedBox(
                    width: 20,
                    height: 20,
                    child: CircularProgressIndicator(strokeWidth: 2, color: GreenColors.backgroundDark),
                  )
                : const Icon(Icons.location_on, color: GreenColors.backgroundDark),
            label: const Text(
              'TÔI ĐÃ ĐẾN ĐIỂM ĐÓN',
              style: TextStyle(fontSize: 15, fontWeight: FontWeight.w900, color: GreenColors.backgroundDark),
            ),
            style: ElevatedButton.styleFrom(
              backgroundColor: GreenColors.primaryEmerald,
              minimumSize: const Size.fromHeight(54),
              shape: RoundedRectangleBorder(borderRadius: BorderRadius.circular(16)),
              elevation: 4,
            ),
          ),
        ],
      );
    } else if (_currentStatus == TripStatus.arrived) {
      return Column(
        children: [
          GreenSwipeButton(
            text: 'TRƯỢT ĐỂ BẮT ĐẦU CHUYẾN ĐI',
            icon: Icons.navigation_rounded,
            isLoading: _isProcessing,
            thumbColor: GreenColors.primaryEmerald,
            onSwipeComplete: _handleStartTrip,
          ),
          if (_waitingCountdownSeconds <= 0) ...[
            const SizedBox(height: 12),
            OutlinedButton.icon(
              onPressed: _isProcessing ? null : _handleCancelTrip,
              icon: const Icon(Icons.cancel, color: GreenColors.errorRed, size: 18),
              label: const Text(
                'HỦY CUỐC (KHÁCH KHÔNG ĐẾN)',
                style: TextStyle(color: GreenColors.errorRed, fontWeight: FontWeight.bold, fontSize: 13),
              ),
              style: OutlinedButton.styleFrom(
                side: const BorderSide(color: GreenColors.errorRed),
                minimumSize: const Size.fromHeight(46),
                shape: RoundedRectangleBorder(borderRadius: BorderRadius.circular(14)),
              ),
            ),
          ],
        ],
      );
    } else if (_currentStatus == TripStatus.inTrip) {
      return GreenSwipeButton(
        text: 'TRƯỢT ĐỂ HOÀN THÀNH CHUYẾN',
        icon: Icons.check_circle_rounded,
        isLoading: _isProcessing,
        thumbColor: GreenColors.electricCyan,
        onSwipeComplete: _handleCompleteTrip,
      );
    }

    return const SizedBox.shrink();
  }
}
