import 'dart:async';
import 'dart:math' as math;
import 'package:flutter/material.dart';
import 'package:flutter/services.dart';
import 'package:core_map/core_map.dart';
import 'package:core_model/core_model.dart';
import 'package:core_network/core_network.dart';
import 'package:core_ui/core_ui.dart';
import '../../../data/repositories/trip_repository.dart';
import '../booking/place_search_sheet.dart';
import '../dispute/trip_dispute_sheet.dart';
import '../payment/impact_receipt_screen.dart';
import '../payment/payment_screen.dart';

class CustomerActiveTripScreen extends StatefulWidget {
  final TripModel trip;
  final TripRepository tripRepository;

  const CustomerActiveTripScreen({
    super.key,
    required this.trip,
    required this.tripRepository,
  });

  @override
  State<CustomerActiveTripScreen> createState() => _CustomerActiveTripScreenState();
}

class _CustomerActiveTripScreenState extends State<CustomerActiveTripScreen>
    with SingleTickerProviderStateMixin {
  late String _currentStatus;
  late String _paymentStatus;
  bool _isCancelling = false;

  // Stomp & Fallback Polling
  final StompService _stompService = StompService();
  void Function({Map<String, String>? unsubscribeHeaders})? _driverLocationUnsub;
  void Function({Map<String, String>? unsubscribeHeaders})? _tripStatusUnsub;
  void Function({Map<String, String>? unsubscribeHeaders})? _simulationUnsub;
  Timer? _fallbackPollingTimer;
  TripSimulationStatusModel? _simulation;
  double _customerLat = 0.0;
  double _customerLng = 0.0;

  // Vehicle Smooth Interpolation (lerp)
  late AnimationController _markerAnimController;
  double _prevLat = 0.0;
  double _prevLng = 0.0;
  double _prevBearing = 0.0;
  double _targetLat = 0.0;
  double _targetLng = 0.0;
  double _targetBearing = 0.0;
  double? _driverLat;
  double? _driverLng;
  double _driverBearing = 0.0;
  String? _subscribedDriverId;

  // ETA & Distance
  int _distanceRemainingM = 0;
  int _etaSeconds = 0;

  // Polyline & Route
  String? _encodedPolyline;

  // Toast / Notification banner for ARRIVED
  bool _showArrivedBanner = false;

  @override
  void initState() {
    super.initState();
    _currentStatus = widget.trip.status;
    _paymentStatus = widget.trip.paymentStatus;
    _showArrivedBanner = _currentStatus == TripStatus.arrived;

    // Giữ null nếu chưa có tọa độ thật từ Backend/Swagger để bản đồ tự căn khung ngay khi nhận tọa độ thật
    _driverLat = widget.trip.driver?.currentLat;
    _driverLng = widget.trip.driver?.currentLng;
    _customerLat = _currentStatus == TripStatus.completed
        ? widget.trip.dropoffLat
        : (_currentStatus == TripStatus.inTrip
            ? (_driverLat ?? widget.trip.pickupLat)
            : widget.trip.pickupLat);
    _customerLng = _currentStatus == TripStatus.completed
        ? widget.trip.dropoffLng
        : (_currentStatus == TripStatus.inTrip
            ? (_driverLng ?? widget.trip.pickupLng)
            : widget.trip.pickupLng);
    _prevLat = _driverLat ?? widget.trip.pickupLat;
    _prevLng = _driverLng ?? widget.trip.pickupLng;
    _targetLat = _prevLat;
    _targetLng = _prevLng;

    _markerAnimController = AnimationController(
      vsync: this,
      duration: const Duration(milliseconds: 450),
    )..addListener(_onMarkerAnimTick);

    _initWebSocketAndTracking();
  }

  void _onMarkerAnimTick() {
    final t = _markerAnimController.value;
    setState(() {
      _driverLat = _prevLat + (_targetLat - _prevLat) * t;
      _driverLng = _prevLng + (_targetLng - _prevLng) * t;
      _driverBearing = _prevBearing + (_targetBearing - _prevBearing) * t;
      if (_currentStatus == TripStatus.inTrip && _driverLat != null && _driverLng != null) {
        _customerLat = _driverLat!;
        _customerLng = _driverLng!;
      }
    });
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

  Future<void> _initWebSocketAndTracking() async {
    try {
      final token = await widget.tripRepository.tripApi.apiClient.tokenStorage.getToken();
      final wsUrl = ApiClient.defaultWsUrl;

      if (token != null && token.isNotEmpty) {
        _stompService.connect(wsUrl, token);

        // 1. Subscribe to Driver Location Stream
        _ensureDriverLocationSubscribed(widget.trip.driver?.driverId);

        // 2. Subscribe to Trip Status Updates
        _tripStatusUnsub = _stompService.subscribeTripStatus(
          widget.trip.tripId,
          _onTripStatusUpdate,
        );

        // 3. Subscribe to Simulation Status (1 min = 1 sec)
        _simulationUnsub = _stompService.subscribeTripSimulation(
          widget.trip.tripId,
          _onSimulationUpdate,
        );
      }

      // 4. Initial tracking & simulation fetch
      await _fetchTrackingSnapshot();

      // 5. Đồng bộ định kỳ mỗi 1s đảm bảo iPhone Simulator & iPhone thật bám sát 1 phút = 1 giây
      _fallbackPollingTimer = Timer.periodic(const Duration(seconds: 1), (_) {
        if (_currentStatus != TripStatus.completed && _currentStatus != TripStatus.cancelled) {
          _fetchTrackingSnapshot();
        }
      });
    } catch (e) {
      debugPrint('[CustomerActiveTrip] Init warning: $e');
    }
  }

  Future<void> _fetchTrackingSnapshot() async {
    // 1. Lấy tracking snapshot từ Redis (độc lập với simulation)
    try {
      final tracking = await widget.tripRepository.getTracking(widget.trip.tripId);
      if (!mounted) return;

      _ensureDriverLocationSubscribed(tracking.driver?.driverId);

      if (tracking.status.isNotEmpty && tracking.status != _currentStatus) {
        _updateTripStatus(tracking.status);
      }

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

      if (tracking.tracking?.etaSeconds != null) {
        _etaSeconds = tracking.tracking!.etaSeconds!;
      }
      if (tracking.tracking?.distanceRemainingM != null) {
        _distanceRemainingM = tracking.tracking!.distanceRemainingM!;
      }
    } catch (e) {
      debugPrint('[CustomerActiveTrip] Tracking snapshot error: $e');
    }

    // 2. Lấy trạng thái mô phỏng (1 phút = 1 giây) độc lập để không bao giờ bị chặn
    try {
      final sim = await widget.tripRepository.getTripSimulation(widget.trip.tripId);
      if (mounted) _applySimulation(sim);
    } catch (e) {
      debugPrint('[CustomerActiveTrip] Simulation snapshot error: $e');
    }

    if (mounted) setState(() {});
  }

  void _onSimulationUpdate(TripSimulationStatusModel sim) {
    if (!mounted) return;
    _applySimulation(sim);
  }

  void _applySimulation(TripSimulationStatusModel sim) {
    _simulation = sim;
    if (sim.routePolyline != null && sim.routePolyline!.isNotEmpty) {
      _encodedPolyline = sim.routePolyline;
    }
    if (sim.driverLat != null && sim.driverLng != null) {
      _animateDriverMarker(sim.driverLat!, sim.driverLng!, null);
    }
    if (_currentStatus == TripStatus.completed) {
      _customerLat = widget.trip.dropoffLat;
      _customerLng = widget.trip.dropoffLng;
    } else if (sim.customerLat != null && sim.customerLng != null) {
      _customerLat = sim.customerLat!;
      _customerLng = sim.customerLng!;
    } else if (_currentStatus == TripStatus.inTrip && sim.driverLat != null && sim.driverLng != null) {
      _customerLat = sim.driverLat!;
      _customerLng = sim.driverLng!;
    } else {
      _customerLat = widget.trip.pickupLat;
      _customerLng = widget.trip.pickupLng;
    }
    if (sim.status != 'IDLE') {
      _etaSeconds = sim.remainingEtaSeconds;
      _distanceRemainingM = sim.remainingDistanceM;
    }
    setState(() {});
  }

  void _onDriverLocationUpdate(DriverLocationModel loc) {
    if (!mounted) return;
    _animateDriverMarker(loc.lat, loc.lng, loc.bearing);

    if (_currentStatus == TripStatus.inTrip) {
      _customerLat = loc.lat;
      _customerLng = loc.lng;
    }
    if (loc.etaSeconds != null) _etaSeconds = loc.etaSeconds!;
    if (loc.distanceRemainingM != null) _distanceRemainingM = loc.distanceRemainingM!;

    setState(() {});
  }

  void _animateDriverMarker(double targetLat, double targetLng, double? providedBearing) {
    // Lần đầu tiên nhận tọa độ thật: đặt thẳng vị trí ngay lập tức (không lerp từ 0,0)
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

    // Bỏ qua nếu tọa độ đích không đổi (tránh reset animation giật/đứng hình khi STOMP + polling trùng nhau)
    if ((targetLat - _targetLat).abs() < 1e-6 && (targetLng - _targetLng).abs() < 1e-6) {
      return;
    }

    double computedBearing = providedBearing ?? _driverBearing;
    final dLat = targetLat - _driverLat!;
    final dLng = targetLng - _driverLng!;
    if (providedBearing == null && (dLat.abs() > 1e-6 || dLng.abs() > 1e-6)) {
      computedBearing = (math.atan2(dLng, dLat) * 180 / math.pi + 360) % 360;
    }

    _prevLat = _driverLat!;
    _prevLng = _driverLng!;
    _prevBearing = _driverBearing;
    _targetLat = targetLat;
    _targetLng = targetLng;
    _targetBearing = computedBearing;

    _markerAnimController.forward(from: 0.0);
  }

  void _onTripStatusUpdate(TripStatusUpdateModel event) {
    if (!mounted) return;
    debugPrint('[CustomerActiveTrip] Status update received: ${event.status}');
    _updateTripStatus(event.status, message: event.message);
  }

  void _updateTripStatus(String newStatus, {String? message}) {
    if (_currentStatus == newStatus) return;

    setState(() {
      _currentStatus = newStatus;
    });

    if (newStatus == TripStatus.arrived) {
      HapticFeedback.heavyImpact();
      setState(() => _showArrivedBanner = true);
      Future.delayed(const Duration(seconds: 6), () {
        if (mounted) setState(() => _showArrivedBanner = false);
      });
    } else if (newStatus == TripStatus.inTrip) {
      HapticFeedback.mediumImpact();
      setState(() => _showArrivedBanner = false);
      _fetchTrackingSnapshot();
    } else if (newStatus == TripStatus.completed) {
      HapticFeedback.heavyImpact();
      _fallbackPollingTimer?.cancel();
      setState(() {
        _customerLat = widget.trip.dropoffLat;
        _customerLng = widget.trip.dropoffLng;
        _driverLat = widget.trip.dropoffLat;
        _driverLng = widget.trip.dropoffLng;
      });
      PlaceSearchSheet.recordCompletedDropoff(widget.trip.dropoffLat, widget.trip.dropoffLng);
      _handleTripCompletedNavigation();
    } else if (newStatus == TripStatus.cancelled) {
      _showCancellationDialog(message ?? 'Chuyến đi đã bị hủy');
    }
  }

  Future<void> _handleCancelTrip() async {
    final reason = await showDialog<String>(
      context: context,
      builder: (ctx) {
        String selectedReason = 'Đổi ý không muốn đi nữa';
        return StatefulBuilder(
          builder: (context, setModalState) => AlertDialog(
            backgroundColor: GreenColors.surfaceDark,
            title: const Text('Hủy chuyến xe', style: TextStyle(color: Colors.white, fontSize: 16)),
            content: Column(
              mainAxisSize: MainAxisSize.min,
              crossAxisAlignment: CrossAxisAlignment.start,
              children: [
                const Text('Vui lòng chọn lý do hủy chuyến:', style: TextStyle(color: Colors.white70, fontSize: 13)),
                const SizedBox(height: 12),
                ...['Đổi ý không muốn đi nữa', 'Thời gian chờ tài xế quá lâu', 'Đặt nhầm điểm đón/điểm đến'].map((r) =>
                    RadioListTile<String>(
                      title: Text(r, style: const TextStyle(color: Colors.white, fontSize: 13)),
                      value: r,
                      groupValue: selectedReason,
                      dense: true,
                      activeColor: GreenColors.primaryEmerald,
                      onChanged: (val) {
                        if (val != null) setModalState(() => selectedReason = val);
                      },
                    )),
              ],
            ),
            actions: [
              TextButton(
                onPressed: () => Navigator.of(ctx).pop(null),
                child: const Text('QUAY LẠI', style: TextStyle(color: Colors.white60)),
              ),
              ElevatedButton(
                onPressed: () => Navigator.of(ctx).pop(selectedReason),
                style: ElevatedButton.styleFrom(backgroundColor: GreenColors.errorRed),
                child: const Text('XÁC NHẬN HỦY', style: TextStyle(color: Colors.white)),
              ),
            ],
          ),
        );
      },
    );

    if (reason != null && mounted) {
      setState(() => _isCancelling = true);
      try {
        await widget.tripRepository.cancelTrip(widget.trip.tripId, reason: reason);
        if (mounted) {
          Navigator.of(context).pop();
        }
      } catch (e) {
        ScaffoldMessenger.of(context).showSnackBar(
          SnackBar(content: Text('Lỗi hủy chuyến: $e'), backgroundColor: GreenColors.errorRed),
        );
      } finally {
        if (mounted) setState(() => _isCancelling = false);
      }
    }
  }

  void _showCancellationDialog(String message) {
    showDialog(
      context: context,
      barrierDismissible: false,
      builder: (ctx) => AlertDialog(
        backgroundColor: GreenColors.surfaceDark,
        title: const Text('Chuyến đi đã bị hủy', style: TextStyle(color: GreenColors.errorRed)),
        content: Text(message, style: const TextStyle(color: Colors.white70, fontSize: 14)),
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

  Future<void> _openDirectOnlinePayment() async {
    final method = PaymentMethod.fromString(widget.trip.paymentMethod);
    final paymentApi = PaymentApi(apiClient: widget.tripRepository.tripApi.apiClient);

    await Navigator.of(context).push(
      MaterialPageRoute(
        builder: (paymentCtx) => PaymentScreen(
          tripId: widget.trip.tripId,
          amountVnd: widget.trip.finalAmountVnd.round(),
          initialMethod: method,
          paymentApi: paymentApi,
          onPaymentSuccess: () {
            if (mounted) {
              setState(() => _paymentStatus = 'PAID');
              ScaffoldMessenger.of(context).showSnackBar(
                SnackBar(
                  content: Text('Đã thanh toán chuyến đi qua ${PaymentMethod.getLabel(method.value)} thành công!'),
                  backgroundColor: GreenColors.primaryDark,
                ),
              );
            }
            if (paymentCtx.mounted) {
              Navigator.of(paymentCtx).pop();
            }
          },
        ),
      ),
    );
  }

  void _handleTripCompletedNavigation() {
    final apiClient = widget.tripRepository.tripApi.apiClient;
    final paymentApi = PaymentApi(apiClient: apiClient);
    final carbonApi = CarbonApi(apiClient: apiClient);

    final method = PaymentMethod.fromString(widget.trip.paymentMethod);
    final needsCheckout = _paymentStatus != 'PAID' &&
        widget.trip.finalAmountVnd > 0 &&
        method != PaymentMethod.cash;

    if (needsCheckout) {
      Navigator.of(context).pushReplacement(
        MaterialPageRoute(
          builder: (paymentCtx) => PaymentScreen(
            tripId: widget.trip.tripId,
            amountVnd: widget.trip.finalAmountVnd.round(),
            initialMethod: method,
            paymentApi: paymentApi,
            onPaymentSuccess: () {
              if (!paymentCtx.mounted) return;
              Navigator.of(paymentCtx).pushReplacement(
                MaterialPageRoute(
                  builder: (receiptCtx) => ImpactReceiptScreen(
                    tripId: widget.trip.tripId,
                    carbonApi: carbonApi,
                    onDone: () => Navigator.of(receiptCtx).popUntil((route) => route.isFirst),
                  ),
                ),
              );
            },
          ),
        ),
      );
      return;
    }

    Navigator.of(context).pushReplacement(
      MaterialPageRoute(
        builder: (receiptCtx) => ImpactReceiptScreen(
          tripId: widget.trip.tripId,
          carbonApi: carbonApi,
          onDone: () => Navigator.of(receiptCtx).popUntil((route) => route.isFirst),
        ),
      ),
    );
  }

  @override
  void dispose() {
    _fallbackPollingTimer?.cancel();
    _markerAnimController.dispose();
    _driverLocationUnsub?.call();
    _tripStatusUnsub?.call();
    _simulationUnsub?.call();
    _stompService.dispose();
    super.dispose();
  }

  @override
  Widget build(BuildContext context) {
    final trip = widget.trip;
    final driver = trip.driver;

    String statusText = _etaSeconds == 0 && _simulation?.hasArrivedDestination == true
        ? 'Tài xế đã tới sát điểm đón!'
        : 'Tài xế đang đến điểm đón (${math.max((_etaSeconds / 60).ceil(), 1)} phút • ${(_distanceRemainingM / 1000).toStringAsFixed(2)} km)';
    Color statusColor = GreenColors.primaryEmerald;
    if (_currentStatus == TripStatus.arrived) {
      statusText = 'Tài xế đã đến điểm đón! Vui lòng ra xe.';
      statusColor = GreenColors.electricCyan;
    } else if (_currentStatus == TripStatus.inTrip) {
      statusText = _etaSeconds == 0 && _simulation?.hasArrivedDestination == true
          ? 'Đã tới điểm trả khách!'
          : 'Đang đến điểm trả (${math.max((_etaSeconds / 60).ceil(), 1)} phút • ${(_distanceRemainingM / 1000).toStringAsFixed(2)} km)';
      statusColor = GreenColors.accentGold;
    } else if (_currentStatus == TripStatus.completed) {
      statusText = 'Chuyến đi đã hoàn thành!';
      statusColor = GreenColors.primaryEmerald;
    }

    return Scaffold(
      appBar: AppBar(
        title: Text('Chuyến #${trip.tripCode.isNotEmpty ? trip.tripCode : "GM-TRIP"}'),
        backgroundColor: GreenColors.backgroundDark,
        elevation: 0,
        leading: IconButton(
          icon: const Icon(Icons.arrow_back_ios_new_rounded, color: Colors.white),
          tooltip: 'Thu nhỏ về trang chủ',
          onPressed: () => Navigator.of(context).maybePop(),
        ),
        actions: [
          IconButton(
            tooltip: 'Khiếu nại / Báo cáo sự cố',
            icon: const Icon(Icons.flag_outlined, color: GreenColors.accentGold),
            onPressed: () {
              showModalBottomSheet<void>(
                context: context,
                isScrollControlled: true,
                backgroundColor: Colors.transparent,
                builder: (_) => TripDisputeSheet(
                  tripId: trip.tripId,
                  disputeApi: DisputeApi(apiClient: widget.tripRepository.tripApi.apiClient),
                ),
              );
            },
          ),
          IconButton(
            icon: const Icon(Icons.help_outline, color: Colors.white70),
            onPressed: () {
              ScaffoldMessenger.of(context).showSnackBar(
                const SnackBar(content: Text('Trung tâm hỗ trợ khách hàng Green Mobility: 1900 6868')),
              );
            },
          ),
        ],
      ),
      body: SafeArea(
        child: SingleChildScrollView(
          padding: const EdgeInsets.all(16.0),
          child: Column(
            crossAxisAlignment: CrossAxisAlignment.stretch,
            children: [
              // 1. ARRIVED Pop-up Banner Toast
              if (_showArrivedBanner)
                Container(
                  margin: const EdgeInsets.only(bottom: 12),
                  padding: const EdgeInsets.symmetric(horizontal: 16, vertical: 14),
                  decoration: BoxDecoration(
                    color: GreenColors.electricCyan.withValues(alpha: 0.2),
                    borderRadius: BorderRadius.circular(16),
                    border: Border.all(color: GreenColors.electricCyan, width: 1.5),
                  ),
                  child: const Row(
                    children: [
                      Icon(Icons.notifications_active, color: GreenColors.electricCyan, size: 26),
                      SizedBox(width: 12),
                      Expanded(
                        child: Text(
                          'Tài xế đã đến điểm đón! Vui lòng ra xe để bắt đầu chuyến đi.',
                          style: TextStyle(color: Colors.white, fontWeight: FontWeight.bold, fontSize: 13),
                        ),
                      ),
                    ],
                  ),
                ),

              // 2. Real-time Status Card + 4-Step Grab/Xanh SM Progress Stepper
              Container(
                padding: const EdgeInsets.symmetric(horizontal: 14, vertical: 12),
                decoration: BoxDecoration(
                  color: statusColor.withValues(alpha: 0.14),
                  borderRadius: BorderRadius.circular(16),
                  border: Border.all(color: statusColor.withValues(alpha: 0.4)),
                ),
                child: Column(
                  children: [
                    Row(
                      children: [
                        Icon(
                          trip.vehicleType.toUpperCase().contains('MOTORBIKE')
                              ? Icons.two_wheeler_rounded
                              : Icons.electric_car_rounded,
                          color: statusColor,
                          size: 22,
                        ),
                        const SizedBox(width: 10),
                        Expanded(
                          child: Text(
                            statusText,
                            style: TextStyle(
                              fontSize: 13,
                              fontWeight: FontWeight.bold,
                              color: statusColor,
                            ),
                          ),
                        ),
                        IconButton(
                          tooltip: 'Chia sẻ hành trình',
                          icon: const Icon(Icons.share_location_rounded, color: Color(0xFF10B981), size: 20),
                          onPressed: _openShareTripSheet,
                        ),
                      ],
                    ),
                    const SizedBox(height: 10),
                    _buildTripProgressStepper(),
                  ],
                ),
              ),
              const SizedBox(height: 12),

              // 3. Grab / Xanh SM Live Street Map with Smooth Lerp Vehicle Marker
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
                vehicleType: trip.vehicleType,
                isSimulationRunning: _simulation?.isRunning ?? false,
                encodedPolyline: _encodedPolyline,
                distanceText: '${(_distanceRemainingM / 1000).toStringAsFixed(2)} km',
                durationText: _etaSeconds == 0 ? '0 phút' : '${math.max((_etaSeconds / 60).ceil(), 1)} phút',
                height: 310,
              ),
              const SizedBox(height: 10),

              // 3.5. Live Coordinates & Simulation Status Strip (synced with Backend 1m = 1s)
              Container(
                padding: const EdgeInsets.symmetric(horizontal: 14, vertical: 10),
                decoration: BoxDecoration(
                  color: GreenColors.surfaceDark,
                  borderRadius: BorderRadius.circular(14),
                  border: Border.all(color: GreenColors.cardBorder),
                ),
                child: Column(
                  crossAxisAlignment: CrossAxisAlignment.start,
                  children: [
                    Row(
                      mainAxisAlignment: MainAxisAlignment.spaceBetween,
                      children: [
                        Text(
                          _simulation?.isRunning == true
                              ? '● Đang di chuyển (1 phút = 1 giây)'
                              : (_simulation?.hasArrivedDestination == true
                                  ? '✓ Đã tới điểm đích'
                                  : '⏸ Xe đang tạm dừng'),
                          style: TextStyle(
                            fontSize: 11,
                            fontWeight: FontWeight.bold,
                            color: _simulation?.isRunning == true
                                ? GreenColors.primaryEmerald
                                : GreenColors.accentGold,
                          ),
                        ),
                        if (_simulation != null && _simulation!.totalDemoSeconds > 0)
                          Text(
                            '${(_simulation!.progress * 100).round()}%',
                            style: const TextStyle(fontSize: 11, fontWeight: FontWeight.bold, color: GreenColors.electricCyan),
                          ),
                      ],
                    ),
                    const SizedBox(height: 4),
                    Text(
                      'Tài xế: ${_driverLat != null && _driverLng != null ? "${_driverLat!.toStringAsFixed(5)}, ${_driverLng!.toStringAsFixed(5)}" : "Đang định vị..."}',
                      style: const TextStyle(fontSize: 11, color: Colors.white70),
                    ),
                    Text(
                      'Vị trí của bạn (${_currentStatus == TripStatus.inTrip ? "trên xe" : "điểm đón"}): ${_customerLat.toStringAsFixed(5)}, ${_customerLng.toStringAsFixed(5)}',
                      style: const TextStyle(fontSize: 11, color: Colors.white54),
                    ),
                  ],
                ),
              ),
              const SizedBox(height: 14),

              // 4. Driver & Vehicle Information Card
              Container(
                padding: const EdgeInsets.all(16),
                decoration: BoxDecoration(
                  color: GreenColors.surfaceDark,
                  borderRadius: BorderRadius.circular(20),
                  border: Border.all(color: GreenColors.cardBorder),
                ),
                child: Column(
                  children: [
                    Row(
                      children: [
                        CircleAvatar(
                          radius: 26,
                          backgroundColor: GreenColors.primaryEmerald.withValues(alpha: 0.2),
                          child: Text(
                            driver?.fullName.isNotEmpty == true ? driver!.fullName[0].toUpperCase() : 'H',
                            style: const TextStyle(fontSize: 20, fontWeight: FontWeight.bold, color: GreenColors.primaryEmerald),
                          ),
                        ),
                        const SizedBox(width: 12),
                        Expanded(
                          child: Column(
                            crossAxisAlignment: CrossAxisAlignment.start,
                            children: [
                              Text(
                                driver?.fullName ?? 'Nguyễn Văn Hùng',
                                style: const TextStyle(fontSize: 15, fontWeight: FontWeight.bold, color: Colors.white),
                              ),
                              const SizedBox(height: 3),
                              Row(
                                children: [
                                  const Icon(Icons.star, color: GreenColors.accentGold, size: 15),
                                  const SizedBox(width: 4),
                                  Text(
                                    '${driver?.ratingAvg ?? 4.95}',
                                    style: const TextStyle(fontSize: 12, fontWeight: FontWeight.bold, color: Colors.white),
                                  ),
                                  const SizedBox(width: 6),
                                  const Text('• Tài xế 5 sao', style: TextStyle(fontSize: 11, color: Colors.white54)),
                                ],
                              ),
                            ],
                          ),
                        ),
                        IconButton(
                          icon: const Icon(Icons.phone, color: GreenColors.primaryEmerald),
                          onPressed: () {
                            ScaffoldMessenger.of(context).showSnackBar(
                              SnackBar(content: Text('Đang gọi cho tài xế: ${driver?.phoneNumber ?? "0912 345 678"}')),
                            );
                          },
                        ),
                        IconButton(
                          icon: const Icon(Icons.chat_bubble_outline, color: GreenColors.electricCyan),
                          onPressed: () {
                            ScaffoldMessenger.of(context).showSnackBar(
                              const SnackBar(content: Text('Đang mở hộp thoại chat với tài xế...')),
                            );
                          },
                        ),
                      ],
                    ),
                    const Divider(height: 20, color: Colors.white10),
                    Row(
                      mainAxisAlignment: MainAxisAlignment.spaceBetween,
                      children: [
                        Column(
                          crossAxisAlignment: CrossAxisAlignment.start,
                          children: [
                            const Text('PHƯƠNG TIỆN', style: TextStyle(fontSize: 10, color: Colors.white54)),
                            const SizedBox(height: 2),
                            Text(
                              driver?.vehicleModel ?? 'VinFast VF e34 (Xanh Lục)',
                              style: const TextStyle(fontSize: 13, fontWeight: FontWeight.w600, color: Colors.white),
                            ),
                          ],
                        ),
                        Container(
                          padding: const EdgeInsets.symmetric(horizontal: 10, vertical: 5),
                          decoration: BoxDecoration(
                            color: Colors.white10,
                            borderRadius: BorderRadius.circular(8),
                            border: Border.all(color: Colors.white24),
                          ),
                          child: Text(
                            driver?.licensePlate ?? '51K-987.65',
                            style: const TextStyle(fontSize: 13, fontWeight: FontWeight.bold, letterSpacing: 0.8, color: Colors.white),
                          ),
                        ),
                      ],
                    ),
                  ],
                ),
              ),
              const SizedBox(height: 14),

              // 5. Route & Environmental Badge Card
              Container(
                padding: const EdgeInsets.all(16),
                decoration: BoxDecoration(
                  color: GreenColors.cardDark,
                  borderRadius: BorderRadius.circular(20),
                  border: Border.all(color: GreenColors.cardBorder),
                ),
                child: Column(
                  children: [
                    Row(
                      crossAxisAlignment: CrossAxisAlignment.start,
                      children: [
                        const Icon(Icons.radio_button_checked, color: GreenColors.primaryEmerald, size: 16),
                        const SizedBox(width: 10),
                        Expanded(
                          child: Column(
                            crossAxisAlignment: CrossAxisAlignment.start,
                            children: [
                              const Text('Điểm đón', style: TextStyle(fontSize: 10, color: Colors.white54)),
                              Text(trip.pickupAddress, style: const TextStyle(fontSize: 12, color: Colors.white)),
                            ],
                          ),
                        ),
                      ],
                    ),
                    const Padding(
                      padding: EdgeInsets.only(left: 7.0, top: 4, bottom: 4),
                      child: Align(
                        alignment: Alignment.centerLeft,
                        child: SizedBox(height: 14, child: VerticalDivider(color: Colors.white24, thickness: 1.5)),
                      ),
                    ),
                    Row(
                      crossAxisAlignment: CrossAxisAlignment.start,
                      children: [
                        const Icon(Icons.location_on, color: GreenColors.electricCyan, size: 16),
                        const SizedBox(width: 10),
                        Expanded(
                          child: Column(
                            crossAxisAlignment: CrossAxisAlignment.start,
                            children: [
                              const Text('Điểm đến', style: TextStyle(fontSize: 10, color: Colors.white54)),
                              Text(trip.dropoffAddress, style: const TextStyle(fontSize: 12, color: Colors.white)),
                            ],
                          ),
                        ),
                      ],
                    ),
                    const Divider(height: 20, color: Colors.white10),
                    Row(
                      mainAxisAlignment: MainAxisAlignment.spaceBetween,
                      children: [
                        Column(
                          crossAxisAlignment: CrossAxisAlignment.start,
                          children: [
                            const Text('CƯỚC PHÍ', style: TextStyle(fontSize: 10, color: Colors.white54)),
                            Text(
                              GreenFormatters.currencyVnd(trip.finalAmountVnd),
                              style: const TextStyle(fontSize: 17, fontWeight: FontWeight.bold, color: GreenColors.primaryEmerald),
                            ),
                          ],
                        ),
                        Container(
                          padding: const EdgeInsets.symmetric(horizontal: 10, vertical: 5),
                          decoration: BoxDecoration(
                            color: GreenColors.primaryDark.withValues(alpha: 0.3),
                            borderRadius: BorderRadius.circular(10),
                          ),
                          child: Row(
                            children: [
                              const Icon(Icons.eco, color: GreenColors.primaryEmerald, size: 14),
                              const SizedBox(width: 4),
                              Text(
                                '-${trip.co2SavedGrams.round()}g CO2',
                                style: const TextStyle(fontSize: 11, fontWeight: FontWeight.bold, color: GreenColors.primaryEmerald),
                              ),
                            ],
                          ),
                        ),
                      ],
                    ),
                    if ((trip.paymentMethod.toUpperCase() == 'VNPAY' ||
                            trip.paymentMethod.toUpperCase() == 'MOMO') &&
                        trip.finalAmountVnd > 0) ...[
                      const SizedBox(height: 12),
                      if (_paymentStatus == 'PAID')
                        Container(
                          width: double.infinity,
                          padding: const EdgeInsets.symmetric(horizontal: 12, vertical: 10),
                          decoration: BoxDecoration(
                            color: GreenColors.primaryEmerald.withValues(alpha: 0.14),
                            borderRadius: BorderRadius.circular(12),
                            border: Border.all(color: GreenColors.primaryEmerald.withValues(alpha: 0.45)),
                          ),
                          child: Row(
                            mainAxisAlignment: MainAxisAlignment.center,
                            children: [
                              const Icon(Icons.check_circle_rounded, color: GreenColors.primaryEmerald, size: 18),
                              const SizedBox(width: 8),
                              Text(
                                'Đã thanh toán qua ${trip.paymentMethod.toUpperCase()}',
                                style: const TextStyle(
                                  color: GreenColors.primaryEmerald,
                                  fontWeight: FontWeight.bold,
                                  fontSize: 13,
                                ),
                              ),
                            ],
                          ),
                        )
                      else
                        SizedBox(
                          width: double.infinity,
                          child: ElevatedButton.icon(
                            onPressed: _openDirectOnlinePayment,
                            icon: const Icon(Icons.payment_rounded, size: 18, color: GreenColors.backgroundDark),
                            label: Text(
                              'THANH TOÁN ${trip.paymentMethod.toUpperCase()} NGAY',
                              style: const TextStyle(
                                fontWeight: FontWeight.w800,
                                fontSize: 13,
                                color: GreenColors.backgroundDark,
                              ),
                            ),
                            style: ElevatedButton.styleFrom(
                              backgroundColor: GreenColors.electricCyan,
                              padding: const EdgeInsets.symmetric(vertical: 12),
                              shape: RoundedRectangleBorder(borderRadius: BorderRadius.circular(12)),
                            ),
                          ),
                        ),
                    ],
                  ],
                ),
              ),
              const SizedBox(height: 16),

              // 6. Cancel Trip Button (Visible during DRIVER_ARRIVING & ARRIVED)
              if (_currentStatus == TripStatus.driverArriving || _currentStatus == TripStatus.arrived)
                Center(
                  child: TextButton.icon(
                    onPressed: _isCancelling ? null : _handleCancelTrip,
                    icon: _isCancelling
                        ? const SizedBox(
                            width: 14,
                            height: 14,
                            child: CircularProgressIndicator(strokeWidth: 2, color: GreenColors.errorRed),
                          )
                        : const Icon(Icons.close, color: GreenColors.errorRed, size: 16),
                    label: const Text(
                      'HỦY CUỐC XE',
                      style: TextStyle(color: GreenColors.errorRed, fontSize: 13, fontWeight: FontWeight.bold),
                    ),
                  ),
                ),
            ],
          ),
        ),
      ),
    );
  }

  Future<void> _openShareTripSheet() async {
    try {
      final link = await widget.tripRepository.tripApi.createShareLink(widget.trip.tripId);
      if (!mounted) return;
      await showModalBottomSheet<void>(
        context: context,
        backgroundColor: const Color(0xFF0F172A),
        shape: const RoundedRectangleBorder(
          borderRadius: BorderRadius.vertical(top: Radius.circular(20)),
        ),
        builder: (ctx) => Padding(
          padding: const EdgeInsets.all(20),
          child: Column(
            mainAxisSize: MainAxisSize.min,
            crossAxisAlignment: CrossAxisAlignment.start,
            children: [
              const Text(
                'Chia sẻ hành trình trực tiếp',
                style: TextStyle(color: Colors.white, fontSize: 16, fontWeight: FontWeight.bold),
              ),
              const SizedBox(height: 8),
              const Text(
                'Người thân chỉ xem được vị trí xe & lộ trình (SĐT và biển số đầy đủ được ẩn an toàn).',
                style: TextStyle(color: Colors.white60, fontSize: 12),
              ),
              const SizedBox(height: 12),
              SelectableText(
                link.sharePath,
                style: const TextStyle(color: Color(0xFF34D399), fontFamily: 'monospace', fontSize: 12),
              ),
              const SizedBox(height: 14),
              Row(
                children: [
                  Expanded(
                    child: ElevatedButton.icon(
                      icon: const Icon(Icons.copy, size: 16),
                      label: const Text('Sao chép liên kết'),
                      style: ElevatedButton.styleFrom(
                        backgroundColor: const Color(0xFF10B981),
                        foregroundColor: Colors.black,
                      ),
                      onPressed: () {
                        Clipboard.setData(ClipboardData(text: link.sharePath));
                        Navigator.pop(ctx);
                        ScaffoldMessenger.of(context).showSnackBar(
                          const SnackBar(content: Text('Đã sao chép liên kết chia sẻ')),
                        );
                      },
                    ),
                  ),
                  const SizedBox(width: 10),
                  OutlinedButton(
                    onPressed: () async {
                      await widget.tripRepository.tripApi.revokeShareLink(widget.trip.tripId);
                      if (ctx.mounted) Navigator.pop(ctx);
                      if (mounted) {
                        ScaffoldMessenger.of(context).showSnackBar(
                          const SnackBar(content: Text('Đã thu hồi liên kết chia sẻ')),
                        );
                      }
                    },
                    child: const Text('Thu hồi', style: TextStyle(color: Colors.redAccent)),
                  ),
                ],
              ),
            ],
          ),
        ),
      );
    } catch (e) {
      if (mounted) {
        ScaffoldMessenger.of(context).showSnackBar(
          SnackBar(content: Text('Không thể tạo liên kết chia sẻ: $e')),
        );
      }
    }
  }

  Widget _buildTripProgressStepper() {
    int currentStep = 0;
    if (_currentStatus == TripStatus.arrived) {
      currentStep = 1;
    } else if (_currentStatus == TripStatus.inTrip) {
      currentStep = 2;
    } else if (_currentStatus == TripStatus.completed) {
      currentStep = 3;
    }
    const labels = ['Đang đón', 'Đã đến', 'Đang đi', 'Hoàn tất'];

    return Row(
      children: List.generate(labels.length * 2 - 1, (idx) {
        if (idx.isOdd) {
          final lineDone = (idx ~/ 2) < currentStep;
          return Expanded(
            child: Container(
              height: 2.5,
              margin: const EdgeInsets.only(bottom: 14),
              color: lineDone ? GreenColors.primaryEmerald : Colors.white24,
            ),
          );
        }
        final step = idx ~/ 2;
        final done = step <= currentStep;
        return Column(
          mainAxisSize: MainAxisSize.min,
          children: [
            Container(
              width: 18,
              height: 18,
              decoration: BoxDecoration(
                color: done ? GreenColors.primaryEmerald : GreenColors.surfaceDark,
                shape: BoxShape.circle,
                border: Border.all(
                  color: done ? GreenColors.primaryEmerald : Colors.white38,
                  width: 1.5,
                ),
              ),
              child: Icon(
                done ? Icons.check : Icons.circle,
                size: done ? 11 : 6,
                color: done ? GreenColors.backgroundDark : Colors.white38,
              ),
            ),
            const SizedBox(height: 4),
            Text(
              labels[step],
              style: TextStyle(
                fontSize: 9.5,
                fontWeight: done ? FontWeight.bold : FontWeight.w500,
                color: done ? Colors.white : Colors.white54,
              ),
            ),
          ],
        );
      }),
    );
  }
}
