import 'dart:math' as math;
import 'package:flutter/material.dart';
import 'polyline_decoder.dart';

/// Bản đồ Live Tracking chuẩn Grab / Xanh SM dành cho Mobile Apps (Customer & Driver):
/// - Nền bản đồ đường phố thực tế theo chuẩn Web Mercator Slippy Tiles (tùy chọn Sáng Xanh SM / Tối Grab Night)
/// - Tự động chiếu tọa độ sub-pixel khớp chính xác từng con đường, nút giao
/// - Vẽ tách biệt đoạn đã đi (nét đứt mờ) & đoạn còn lại (phát sáng + viền nổi), kèm tuyến dự kiến Pickup -> Dropoff ở chặng 1
/// - Marker xe điện xoay theo hướng di chuyển (bearing), vòng radar sống động, bong bóng ETA ngay trên xe
/// - Hỗ trợ kéo bản đồ (pan), phóng to/thu nhỏ (+/-), căn giữa toàn lộ trình và khóa camera theo xe
class GoongRouteMapView extends StatefulWidget {
  final double pickupLat;
  final double pickupLng;
  final String? pickupTitle;
  final double dropoffLat;
  final double dropoffLng;
  final String? dropoffTitle;
  final String? encodedPolyline;
  final double? driverLat;
  final double? driverLng;
  final double? driverBearing;
  final double? customerLat;
  final double? customerLng;
  final String? tripPhase; // MATCHED | DRIVER_ARRIVING | ARRIVED | IN_TRIP | COMPLETED
  final String? vehicleType;
  final bool isSimulationRunning;
  final String? distanceText;
  final String? durationText;
  final bool showRadarPulse;
  final double height;
  final bool initialDarkStyle;

  const GoongRouteMapView({
    super.key,
    required this.pickupLat,
    required this.pickupLng,
    this.pickupTitle,
    required this.dropoffLat,
    required this.dropoffLng,
    this.dropoffTitle,
    this.encodedPolyline,
    this.driverLat,
    this.driverLng,
    this.driverBearing,
    this.customerLat,
    this.customerLng,
    this.tripPhase,
    this.vehicleType,
    this.isSimulationRunning = false,
    this.distanceText,
    this.durationText,
    this.showRadarPulse = true,
    this.height = 280,
    this.initialDarkStyle = false,
  });

  @override
  State<GoongRouteMapView> createState() => _GoongRouteMapViewState();
}

class _GoongRouteMapViewState extends State<GoongRouteMapView>
    with SingleTickerProviderStateMixin {
  late AnimationController _pulseController;
  late Animation<double> _pulseAnimation;
  List<MapCoordinate> _routePoints = [];

  // Interactive camera state
  double? _centerLat;
  double? _centerLng;
  double _zoom = 14.2;
  bool _followDriver = false;
  bool _userDragged = false;
  late bool _isDarkMap;
  bool _isExpanded = false;

  static const double _tileSize = 256.0;

  @override
  void initState() {
    super.initState();
    _isDarkMap = widget.initialDarkStyle;
    _pulseController = AnimationController(
      vsync: this,
      duration: const Duration(milliseconds: 1700),
    )..repeat();
    _pulseAnimation = Tween<double>(begin: 0.0, end: 1.0).animate(
      CurvedAnimation(parent: _pulseController, curve: Curves.easeOut),
    );
    _decodeRoute();
    _fitCameraToBounds(resetDrag: true);
  }

  @override
  void didUpdateWidget(covariant GoongRouteMapView oldWidget) {
    super.didUpdateWidget(oldWidget);
    final routeChanged = oldWidget.encodedPolyline != widget.encodedPolyline ||
        oldWidget.pickupLat != widget.pickupLat ||
        oldWidget.dropoffLat != widget.dropoffLat ||
        oldWidget.tripPhase != widget.tripPhase;

    final driverAppeared = oldWidget.driverLat == null && widget.driverLat != null;
    final driverJumped = oldWidget.driverLat != null &&
        widget.driverLat != null &&
        ((oldWidget.driverLat! - widget.driverLat!).abs() > 0.0015 ||
            (oldWidget.driverLng! - widget.driverLng!).abs() > 0.0015);
    final driverMovedWithoutPolyline =
        (widget.encodedPolyline == null || widget.encodedPolyline!.isEmpty) &&
            (oldWidget.driverLat != widget.driverLat || oldWidget.driverLng != widget.driverLng);

    if (routeChanged || driverMovedWithoutPolyline) {
      _decodeRoute();
    }

    if (_followDriver && widget.driverLat != null && widget.driverLng != null) {
      _centerLat = widget.driverLat;
      _centerLng = widget.driverLng;
    } else if (!_userDragged && (routeChanged || driverAppeared || driverJumped)) {
      _fitCameraToBounds(resetDrag: false);
    }
  }

  void _decodeRoute() {
    if (widget.encodedPolyline != null && widget.encodedPolyline!.isNotEmpty) {
      _routePoints = GoongPolylineDecoder.decode(widget.encodedPolyline!);
    } else {
      final isLeg1 = widget.tripPhase == 'MATCHED' || widget.tripPhase == 'DRIVER_ARRIVING';
      if (isLeg1 && widget.driverLat != null && widget.driverLng != null) {
        _routePoints = [
          MapCoordinate(widget.driverLat!, widget.driverLng!),
          MapCoordinate(widget.pickupLat, widget.pickupLng),
        ];
      } else {
        _routePoints = [
          MapCoordinate(widget.pickupLat, widget.pickupLng),
          MapCoordinate(widget.dropoffLat, widget.dropoffLng),
        ];
      }
    }
  }

  void _fitCameraToBounds({required bool resetDrag}) {
    if (resetDrag) {
      _userDragged = false;
      _followDriver = false;
    }
    final pts = <MapCoordinate>[
      MapCoordinate(widget.pickupLat, widget.pickupLng),
      MapCoordinate(widget.dropoffLat, widget.dropoffLng),
      ..._routePoints,
      if (widget.driverLat != null && widget.driverLng != null)
        MapCoordinate(widget.driverLat!, widget.driverLng!),
    ];

    double minLat = pts.first.latitude;
    double maxLat = pts.first.latitude;
    double minLng = pts.first.longitude;
    double maxLng = pts.first.longitude;
    for (final p in pts) {
      if (p.latitude < minLat) minLat = p.latitude;
      if (p.latitude > maxLat) maxLat = p.latitude;
      if (p.longitude < minLng) minLng = p.longitude;
      if (p.longitude > maxLng) maxLng = p.longitude;
    }

    _centerLat = (minLat + maxLat) / 2.0;
    _centerLng = (minLng + maxLng) / 2.0;

    final latSpan = math.max((maxLat - minLat).abs(), 0.004);
    final lngSpan = math.max((maxLng - minLng).abs(), 0.004);
    final maxSpan = math.max(latSpan * 1.45, lngSpan * 1.15);
    // Approximate zoom level for ~340px viewport
    final computedZoom = (math.log(360.0 / maxSpan) / math.ln2) - 0.55;
    _zoom = computedZoom.clamp(11.5, 16.5);
  }

  @override
  void dispose() {
    _pulseController.dispose();
    super.dispose();
  }

  // --- Web Mercator Projection Helpers ---
  double _worldSize(double zoom) => _tileSize * math.pow(2.0, zoom);

  double _lngToWorldX(double lng, double zoom) {
    return ((lng + 180.0) / 360.0) * _worldSize(zoom);
  }

  double _latToWorldY(double lat, double zoom) {
    final clamped = lat.clamp(-85.05112878, 85.05112878);
    final sinLat = math.sin(clamped * math.pi / 180.0);
    final y = 0.5 - math.log((1 + sinLat) / (1 - sinLat)) / (4 * math.pi);
    return y * _worldSize(zoom);
  }

  double _worldXToLng(double wx, double zoom) {
    return (wx / _worldSize(zoom)) * 360.0 - 180.0;
  }

  double _worldYToLat(double wy, double zoom) {
    final n = math.pi - 2.0 * math.pi * wy / _worldSize(zoom);
    final expN = math.exp(n);
    final sinhN = (expN - 1.0 / expN) / 2.0;
    return (180.0 / math.pi) * math.atan(sinhN);
  }

  Offset _latLngToScreen(double lat, double lng, Size size, double centerLat, double centerLng, double zoom) {
    final cx = _lngToWorldX(centerLng, zoom);
    final cy = _latToWorldY(centerLat, zoom);
    final px = _lngToWorldX(lng, zoom);
    final py = _latToWorldY(lat, zoom);
    return Offset(size.width / 2.0 + (px - cx), size.height / 2.0 + (py - cy));
  }

  void _handlePanUpdate(DragUpdateDetails details) {
    final cLat = _centerLat ?? widget.pickupLat;
    final cLng = _centerLng ?? widget.pickupLng;
    final cx = _lngToWorldX(cLng, _zoom) - details.delta.dx;
    final cy = _latToWorldY(cLat, _zoom) - details.delta.dy;
    setState(() {
      _userDragged = true;
      _followDriver = false;
      _centerLng = _worldXToLng(cx, _zoom);
      _centerLat = _worldYToLat(cy, _zoom);
    });
  }

  Widget _buildTileLayer(Size size, double centerLat, double centerLng, double zoom) {
    final tileZoom = zoom.round().clamp(10, 18);
    final scale = math.pow(2.0, zoom - tileZoom).toDouble();
    final scaledTile = _tileSize * scale;

    final cxTile = _lngToWorldX(centerLng, tileZoom.toDouble()) / _tileSize;
    final cyTile = _latToWorldY(centerLat, tileZoom.toDouble()) / _tileSize;

    final halfCols = (size.width / scaledTile / 2.0).ceil() + 1;
    final halfRows = (size.height / scaledTile / 2.0).ceil() + 1;

    final startX = cxTile.floor() - halfCols;
    final endX = cxTile.floor() + halfCols;
    final startY = cyTile.floor() - halfRows;
    final endY = cyTile.floor() + halfRows;
    final maxTileIndex = (1 << tileZoom) - 1;

    final tiles = <Widget>[];
    for (int tx = startX; tx <= endX; tx++) {
      for (int ty = startY; ty <= endY; ty++) {
        if (ty < 0 || ty > maxTileIndex) continue;
        final wrappedX = ((tx % (maxTileIndex + 1)) + (maxTileIndex + 1)) % (maxTileIndex + 1);
        final left = size.width / 2.0 + (tx - cxTile) * scaledTile;
        final top = size.height / 2.0 + (ty - cyTile) * scaledTile;

        final url = 'https://tile.openstreetmap.org/$tileZoom/$wrappedX/$ty.png';
        tiles.add(
          Positioned(
            left: left,
            top: top,
            width: scaledTile + 0.8,
            height: scaledTile + 0.8,
            child: Image.network(
              url,
              fit: BoxFit.cover,
              gaplessPlayback: true,
              headers: const {'User-Agent': 'GreenMobilityApp/1.0 (UIT Thesis)'},
              errorBuilder: (_, __, ___) => Container(
                color: _isDarkMap ? const Color(0xFF0E172A) : const Color(0xFFE9F2EE),
              ),
            ),
          ),
        );
      }
    }

    Widget tileStack = Stack(children: tiles);
    if (_isDarkMap) {
      // Bộ lọc Dark Tactical Xanh SM cho OSM raster tiles (dễ nhìn route phát sáng)
      tileStack = ColorFiltered(
        colorFilter: const ColorFilter.matrix(<double>[
          -0.82, 0, 0, 0, 225,
          0, -0.78, 0, 0, 232,
          0, 0, -0.70, 0, 240,
          0, 0, 0, 1, 0,
        ]),
        child: tileStack,
      );
    } else {
      // Bộ lọc Xanh SM / Grab Daylight nhẹ dịu mắt
      tileStack = ColorFiltered(
        colorFilter: const ColorFilter.matrix(<double>[
          0.95, 0, 0, 0, 6,
          0, 0.99, 0, 0, 5,
          0, 0, 0.96, 0, 4,
          0, 0, 0, 1, 0,
        ]),
        child: tileStack,
      );
    }
    return tileStack;
  }

  @override
  Widget build(BuildContext context) {
    final effectiveHeight = _isExpanded ? math.max(widget.height + 140, 420.0) : widget.height;
    final centerLat = _centerLat ?? widget.pickupLat;
    final centerLng = _centerLng ?? widget.pickupLng;
    final isLeg1 = widget.tripPhase == 'MATCHED' || widget.tripPhase == 'DRIVER_ARRIVING';
    final isInTrip = widget.tripPhase == 'IN_TRIP';
    final isMotorbike = (widget.vehicleType ?? '').toUpperCase().contains('MOTORBIKE');

    return AnimatedContainer(
      duration: const Duration(milliseconds: 240),
      curve: Curves.easeOutCubic,
      height: effectiveHeight,
      width: double.infinity,
      decoration: BoxDecoration(
        color: _isDarkMap ? const Color(0xFF0B132B) : const Color(0xFFE9F2EE),
        borderRadius: BorderRadius.circular(22),
        border: Border.all(
          color: _isDarkMap
              ? const Color(0xFF1E293B)
              : const Color(0xFF10B981).withValues(alpha: 0.35),
          width: 1.4,
        ),
        boxShadow: [
          BoxShadow(
            color: Colors.black.withValues(alpha: 0.35),
            blurRadius: 18,
            offset: const Offset(0, 6),
          ),
        ],
      ),
      clipBehavior: Clip.antiAlias,
      child: LayoutBuilder(
        builder: (context, constraints) {
          final size = Size(constraints.maxWidth, constraints.maxHeight);
          final pickupScreen = _latLngToScreen(widget.pickupLat, widget.pickupLng, size, centerLat, centerLng, _zoom);
          final dropoffScreen = _latLngToScreen(widget.dropoffLat, widget.dropoffLng, size, centerLat, centerLng, _zoom);
          final driverScreen = (widget.driverLat != null && widget.driverLng != null)
              ? _latLngToScreen(widget.driverLat!, widget.driverLng!, size, centerLat, centerLng, _zoom)
              : null;
          final routeScreenPts = _routePoints
              .map((p) => _latLngToScreen(p.latitude, p.longitude, size, centerLat, centerLng, _zoom))
              .toList();

          return GestureDetector(
            onPanUpdate: _handlePanUpdate,
            child: Stack(
              children: [
                // 1. Real Street Map Tiles (Web Mercator)
                Positioned.fill(
                  child: _buildTileLayer(size, centerLat, centerLng, _zoom),
                ),

                // 2. Polyline Route + Traveled Trail + Radar Pulse Overlay
                Positioned.fill(
                  child: AnimatedBuilder(
                    animation: _pulseAnimation,
                    builder: (context, _) {
                      return CustomPaint(
                        size: size,
                        painter: _GrabRouteOverlayPainter(
                          pickupOffset: pickupScreen,
                          dropoffOffset: dropoffScreen,
                          driverOffset: driverScreen,
                          routeOffsets: routeScreenPts,
                          isLeg1: isLeg1,
                          isInTrip: isInTrip,
                          isDarkMap: _isDarkMap,
                          pulseValue: widget.showRadarPulse ? _pulseAnimation.value : 0.0,
                          isMoving: widget.isSimulationRunning,
                        ),
                      );
                    },
                  ),
                ),

                // 3. Pickup Pin (Grab/Xanh SM Emerald Pin + Customer Badge in Leg 1)
                Positioned(
                  left: pickupScreen.dx - 16,
                  top: pickupScreen.dy - 32,
                  child: _buildLocationPin(
                    color: const Color(0xFF00B873),
                    icon: isLeg1 ? Icons.person_pin_circle_rounded : Icons.trip_origin_rounded,
                    label: isLeg1 ? 'Khách chờ' : 'Đón',
                  ),
                ),

                // 4. Dropoff Pin (Coral Destination Flag)
                Positioned(
                  left: dropoffScreen.dx - 16,
                  top: dropoffScreen.dy - 32,
                  child: _buildLocationPin(
                    color: const Color(0xFFEF4444),
                    icon: Icons.flag_rounded,
                    label: 'Điểm đến',
                  ),
                ),

                // 5. Moving EV Marker (Rotated by Bearing + Floating ETA Bubble)
                if (driverScreen != null)
                  Positioned(
                    left: driverScreen.dx - 46,
                    top: driverScreen.dy - 50,
                    child: IgnorePointer(
                      child: SizedBox(
                        width: 92,
                        child: Column(
                          mainAxisSize: MainAxisSize.min,
                          children: [
                            // Floating Grab/Xanh SM ETA Pill right above vehicle
                            if (widget.durationText != null || widget.distanceText != null)
                              Container(
                                padding: const EdgeInsets.symmetric(horizontal: 7, vertical: 3),
                                decoration: BoxDecoration(
                                  color: const Color(0xFF0F172A).withValues(alpha: 0.92),
                                  borderRadius: BorderRadius.circular(10),
                                  border: Border.all(
                                    color: isInTrip
                                        ? const Color(0xFF00D285)
                                        : const Color(0xFFF59E0B),
                                    width: 1.2,
                                  ),
                                  boxShadow: [
                                    BoxShadow(
                                      color: Colors.black.withValues(alpha: 0.35),
                                      blurRadius: 6,
                                    ),
                                  ],
                                ),
                                child: Text(
                                  widget.durationText ?? widget.distanceText ?? '',
                                  style: const TextStyle(
                                    color: Colors.white,
                                    fontSize: 10,
                                    fontWeight: FontWeight.w800,
                                  ),
                                  maxLines: 1,
                                  overflow: TextOverflow.ellipsis,
                                ),
                              ),
                            const SizedBox(height: 3),
                            // EV Icon Badge (upright motorbike/car icon + rotated heading ring)
                            Stack(
                              alignment: Alignment.center,
                              children: [
                                Transform.rotate(
                                  angle: ((widget.driverBearing ?? 0.0) * math.pi / 180.0),
                                  child: SizedBox(
                                    width: 44,
                                    height: 44,
                                    child: Align(
                                      alignment: Alignment.topCenter,
                                      child: Icon(
                                        Icons.arrow_drop_up_rounded,
                                        color: isInTrip
                                            ? const Color(0xFF00D285)
                                            : const Color(0xFFF59E0B),
                                        size: 16,
                                      ),
                                    ),
                                  ),
                                ),
                                Container(
                                  width: 34,
                                  height: 34,
                                  decoration: BoxDecoration(
                                    gradient: LinearGradient(
                                      colors: isInTrip
                                          ? const [Color(0xFF00D285), Color(0xFF059669)]
                                          : const [Color(0xFFF59E0B), Color(0xFFD97706)],
                                      begin: Alignment.topCenter,
                                      end: Alignment.bottomCenter,
                                    ),
                                    shape: BoxShape.circle,
                                    border: Border.all(color: Colors.white, width: 2.5),
                                    boxShadow: [
                                      BoxShadow(
                                        color: (isInTrip
                                                ? const Color(0xFF00D285)
                                                : const Color(0xFFF59E0B))
                                            .withValues(alpha: 0.55),
                                        blurRadius: 12,
                                        spreadRadius: 1,
                                      ),
                                    ],
                                  ),
                                  child: Icon(
                                    isMotorbike
                                        ? Icons.two_wheeler_rounded
                                        : Icons.directions_car_rounded,
                                    color: Colors.white,
                                    size: 18,
                                  ),
                                ),
                              ],
                            ),
                          ],
                        ),
                      ),
                    ),
                  ),

                // 6. Top Floating Status & ETA Pill (Grab / Xanh SM Style)
                Positioned(
                  top: 10,
                  left: 10,
                  right: 54,
                  child: Row(
                    children: [
                      Container(
                        padding: const EdgeInsets.symmetric(horizontal: 10, vertical: 6),
                        decoration: BoxDecoration(
                          color: const Color(0xFF0F172A).withValues(alpha: 0.88),
                          borderRadius: BorderRadius.circular(14),
                          border: Border.all(
                            color: widget.isSimulationRunning
                                ? const Color(0xFF00D285)
                                : const Color(0xFF334155),
                          ),
                          boxShadow: [
                            BoxShadow(
                              color: Colors.black.withValues(alpha: 0.25),
                              blurRadius: 8,
                            ),
                          ],
                        ),
                        child: Row(
                          mainAxisSize: MainAxisSize.min,
                          children: [
                            Container(
                              width: 8,
                              height: 8,
                              decoration: BoxDecoration(
                                color: widget.isSimulationRunning
                                    ? const Color(0xFF00D285)
                                    : const Color(0xFFF59E0B),
                                shape: BoxShape.circle,
                              ),
                            ),
                            const SizedBox(width: 6),
                            Text(
                              widget.isSimulationRunning
                                  ? 'LIVE'
                                  : (isInTrip ? 'ĐANG CHỞ' : (isLeg1 ? 'ĐANG ĐÓN' : 'BẢN ĐỒ')),
                              style: const TextStyle(
                                color: Colors.white,
                                fontSize: 10,
                                fontWeight: FontWeight.w800,
                                letterSpacing: 0.5,
                              ),
                            ),
                            if (widget.distanceText != null && widget.distanceText!.isNotEmpty) ...[
                              const SizedBox(width: 6),
                              Text(
                                '• ${widget.distanceText}',
                                style: const TextStyle(
                                  color: Color(0xFFA7F3D0),
                                  fontSize: 11,
                                  fontWeight: FontWeight.bold,
                                ),
                              ),
                            ],
                            if (widget.durationText != null && widget.durationText!.isNotEmpty) ...[
                              const SizedBox(width: 4),
                              Text(
                                '(${widget.durationText})',
                                style: const TextStyle(
                                  color: Colors.white70,
                                  fontSize: 10,
                                  fontWeight: FontWeight.w600,
                                ),
                              ),
                            ],
                          ],
                        ),
                      ),
                    ],
                  ),
                ),

                // 7. Right Interactive Map Controls (Zoom, Center, Follow, Light/Dark, Expand)
                Positioned(
                  top: 10,
                  right: 10,
                  child: Column(
                    children: [
                      _buildMapControlButton(
                        icon: _isExpanded ? Icons.close_fullscreen_rounded : Icons.open_in_full_rounded,
                        tooltip: _isExpanded ? 'Thu gọn bản đồ' : 'Mở rộng bản đồ',
                        onTap: () => setState(() => _isExpanded = !_isExpanded),
                      ),
                      const SizedBox(height: 6),
                      _buildMapControlButton(
                        icon: _isDarkMap ? Icons.light_mode_rounded : Icons.dark_mode_rounded,
                        tooltip: _isDarkMap ? 'Bản đồ sáng Xanh SM' : 'Bản đồ đêm',
                        onTap: () => setState(() => _isDarkMap = !_isDarkMap),
                      ),
                      const SizedBox(height: 6),
                      _buildMapControlButton(
                        icon: Icons.add_rounded,
                        tooltip: 'Phóng to',
                        onTap: () => setState(() {
                          _userDragged = true;
                          _zoom = (_zoom + 0.8).clamp(11.0, 17.5);
                        }),
                      ),
                      const SizedBox(height: 4),
                      _buildMapControlButton(
                        icon: Icons.remove_rounded,
                        tooltip: 'Thu nhỏ',
                        onTap: () => setState(() {
                          _userDragged = true;
                          _zoom = (_zoom - 0.8).clamp(11.0, 17.5);
                        }),
                      ),
                      const SizedBox(height: 6),
                      _buildMapControlButton(
                        icon: _followDriver ? Icons.gps_fixed_rounded : Icons.center_focus_strong_rounded,
                        tooltip: _followDriver ? 'Đang bám theo xe' : 'Căn giữa lộ trình',
                        active: _followDriver,
                        onTap: () => setState(() {
                          if (!_followDriver && widget.driverLat != null && widget.driverLng != null) {
                            _followDriver = true;
                            _centerLat = widget.driverLat;
                            _centerLng = widget.driverLng;
                            _zoom = math.max(_zoom, 15.2);
                          } else {
                            _fitCameraToBounds(resetDrag: true);
                          }
                        }),
                      ),
                    ],
                  ),
                ),

                // 8. Bottom Compact Legend Pill
                Positioned(
                  bottom: 10,
                  left: 10,
                  right: 54,
                  child: Container(
                    padding: const EdgeInsets.symmetric(horizontal: 10, vertical: 5),
                    decoration: BoxDecoration(
                      color: const Color(0xFF0F172A).withValues(alpha: 0.82),
                      borderRadius: BorderRadius.circular(12),
                    ),
                    child: Row(
                      children: [
                        _buildLegendDot(const Color(0xFF00B873), widget.pickupTitle ?? 'Điểm đón'),
                        const SizedBox(width: 10),
                        _buildLegendDot(const Color(0xFFEF4444), widget.dropoffTitle ?? 'Điểm đến'),
                      ],
                    ),
                  ),
                ),
              ],
            ),
          );
        },
      ),
    );
  }

  Widget _buildLocationPin({
    required Color color,
    required IconData icon,
    required String label,
  }) {
    return IgnorePointer(
      child: Column(
        mainAxisSize: MainAxisSize.min,
        children: [
          Container(
            width: 30,
            height: 30,
            decoration: BoxDecoration(
              color: color,
              shape: BoxShape.circle,
              border: Border.all(color: Colors.white, width: 2.5),
              boxShadow: [
                BoxShadow(
                  color: color.withValues(alpha: 0.5),
                  blurRadius: 8,
                  offset: const Offset(0, 3),
                ),
              ],
            ),
            child: Icon(icon, color: Colors.white, size: 16),
          ),
          const SizedBox(height: 2),
          Container(
            padding: const EdgeInsets.symmetric(horizontal: 5, vertical: 1.5),
            decoration: BoxDecoration(
              color: const Color(0xFF0F172A).withValues(alpha: 0.88),
              borderRadius: BorderRadius.circular(6),
            ),
            child: Text(
              label,
              style: const TextStyle(color: Colors.white, fontSize: 9, fontWeight: FontWeight.w700),
            ),
          ),
        ],
      ),
    );
  }

  Widget _buildMapControlButton({
    required IconData icon,
    required String tooltip,
    required VoidCallback onTap,
    bool active = false,
  }) {
    return Material(
      color: active
          ? const Color(0xFF00D285)
          : const Color(0xFF0F172A).withValues(alpha: 0.88),
      borderRadius: BorderRadius.circular(10),
      elevation: 4,
      child: InkWell(
        onTap: onTap,
        borderRadius: BorderRadius.circular(10),
        child: Tooltip(
          message: tooltip,
          child: SizedBox(
            width: 34,
            height: 34,
            child: Icon(
              icon,
              size: 18,
              color: active ? const Color(0xFF0F172A) : Colors.white,
            ),
          ),
        ),
      ),
    );
  }

  Widget _buildLegendDot(Color color, String text) {
    return Expanded(
      child: Row(
        mainAxisSize: MainAxisSize.min,
        children: [
          Container(
            width: 8,
            height: 8,
            decoration: BoxDecoration(color: color, shape: BoxShape.circle),
          ),
          const SizedBox(width: 5),
          Expanded(
            child: Text(
              text,
              style: const TextStyle(color: Colors.white, fontSize: 10, fontWeight: FontWeight.w600),
              maxLines: 1,
              overflow: TextOverflow.ellipsis,
            ),
          ),
        ],
      ),
    );
  }
}

class _GrabRouteOverlayPainter extends CustomPainter {
  final Offset pickupOffset;
  final Offset dropoffOffset;
  final Offset? driverOffset;
  final List<Offset> routeOffsets;
  final bool isLeg1;
  final bool isInTrip;
  final bool isDarkMap;
  final double pulseValue;
  final bool isMoving;

  _GrabRouteOverlayPainter({
    required this.pickupOffset,
    required this.dropoffOffset,
    required this.driverOffset,
    required this.routeOffsets,
    required this.isLeg1,
    required this.isInTrip,
    required this.isDarkMap,
    required this.pulseValue,
    required this.isMoving,
  });

  @override
  void paint(Canvas canvas, Size size) {
    // 1. Ở chặng 1 (đang đón khách), vẽ thêm tuyến dự kiến Pickup -> Dropoff nét đứt mờ
    if (isLeg1) {
      _drawDashedLine(
        canvas,
        pickupOffset,
        dropoffOffset,
        Paint()
          ..color = const Color(0xFF06B6D4).withValues(alpha: isDarkMap ? 0.55 : 0.65)
          ..strokeWidth = 3.0
          ..strokeCap = StrokeCap.round,
      );
    }

    // 2. Vẽ tuyến đường chính (tách đoạn đã đi vs đoạn còn lại chuẩn Grab / Xanh SM)
    if (routeOffsets.length >= 2) {
      int splitIdx = 0;
      if (driverOffset != null) {
        double bestDistSq = double.infinity;
        for (int i = 0; i < routeOffsets.length; i++) {
          final dx = routeOffsets[i].dx - driverOffset!.dx;
          final dy = routeOffsets[i].dy - driverOffset!.dy;
          final dSq = dx * dx + dy * dy;
          if (dSq < bestDistSq) {
            bestDistSq = dSq;
            splitIdx = i;
          }
        }
      }

      // 2a. Đoạn đã đi (mờ phía sau xe)
      if (splitIdx > 0) {
        final traveledPath = Path()..moveTo(routeOffsets.first.dx, routeOffsets.first.dy);
        for (int i = 1; i <= splitIdx; i++) {
          traveledPath.lineTo(routeOffsets[i].dx, routeOffsets[i].dy);
        }
        if (driverOffset != null) {
          traveledPath.lineTo(driverOffset!.dx, driverOffset!.dy);
        }
        canvas.drawPath(
          traveledPath,
          Paint()
            ..color = isDarkMap
                ? Colors.white.withValues(alpha: 0.28)
                : const Color(0xFF64748B).withValues(alpha: 0.45)
            ..strokeWidth = 4.0
            ..style = PaintingStyle.stroke
            ..strokeCap = StrokeCap.round
            ..strokeJoin = StrokeJoin.round,
        );
      }

      // 2b. Đoạn còn lại phía trước xe (viền nổi + lõi Xanh SM / Amber phát sáng)
      final remainingPath = Path();
      final startPt = driverOffset ?? routeOffsets[splitIdx];
      remainingPath.moveTo(startPt.dx, startPt.dy);
      for (int i = splitIdx + 1; i < routeOffsets.length; i++) {
        remainingPath.lineTo(routeOffsets[i].dx, routeOffsets[i].dy);
      }

      final routeColor = isLeg1 ? const Color(0xFFF59E0B) : const Color(0xFF00C27A);
      // Outer glow
      canvas.drawPath(
        remainingPath,
        Paint()
          ..color = routeColor.withValues(alpha: 0.28)
          ..strokeWidth = 11.0
          ..style = PaintingStyle.stroke
          ..strokeCap = StrokeCap.round
          ..strokeJoin = StrokeJoin.round,
      );
      // Crisp border casing (like Grab / Google Maps)
      canvas.drawPath(
        remainingPath,
        Paint()
          ..color = isDarkMap ? const Color(0xFF0F172A) : Colors.white
          ..strokeWidth = 7.5
          ..style = PaintingStyle.stroke
          ..strokeCap = StrokeCap.round
          ..strokeJoin = StrokeJoin.round,
      );
      // Core emerald/amber route line
      canvas.drawPath(
        remainingPath,
        Paint()
          ..color = routeColor
          ..strokeWidth = 4.8
          ..style = PaintingStyle.stroke
          ..strokeCap = StrokeCap.round
          ..strokeJoin = StrokeJoin.round,
      );
    }

    // 3. Vòng radar phát sáng xung quanh xe (hoặc điểm đón)
    if (pulseValue > 0) {
      final pulseCenter = driverOffset ?? pickupOffset;
      final pulseColor = isLeg1 ? const Color(0xFFF59E0B) : const Color(0xFF00D285);
      final radius = 14.0 + pulseValue * (isMoving ? 30.0 : 22.0);
      final opacity = (1.0 - pulseValue).clamp(0.0, 1.0) * 0.55;
      canvas.drawCircle(
        pulseCenter,
        radius,
        Paint()
          ..color = pulseColor.withValues(alpha: opacity * 0.35)
          ..style = PaintingStyle.fill,
      );
      canvas.drawCircle(
        pulseCenter,
        radius,
        Paint()
          ..color = pulseColor.withValues(alpha: opacity)
          ..style = PaintingStyle.stroke
          ..strokeWidth = 2.0,
      );
    }
  }

  void _drawDashedLine(Canvas canvas, Offset a, Offset b, Paint paint) {
    final dx = b.dx - a.dx;
    final dy = b.dy - a.dy;
    final totalLen = math.sqrt(dx * dx + dy * dy);
    if (totalLen < 2) return;
    const dashLen = 7.0;
    const gapLen = 6.0;
    double dist = 0.0;
    while (dist < totalLen) {
      final t1 = dist / totalLen;
      final t2 = math.min(dist + dashLen, totalLen) / totalLen;
      canvas.drawLine(
        Offset(a.dx + dx * t1, a.dy + dy * t1),
        Offset(a.dx + dx * t2, a.dy + dy * t2),
        paint,
      );
      dist += dashLen + gapLen;
    }
  }

  @override
  bool shouldRepaint(covariant _GrabRouteOverlayPainter oldDelegate) {
    return oldDelegate.pulseValue != pulseValue ||
        oldDelegate.driverOffset != driverOffset ||
        oldDelegate.pickupOffset != pickupOffset ||
        oldDelegate.dropoffOffset != dropoffOffset ||
        oldDelegate.routeOffsets != routeOffsets ||
        oldDelegate.isLeg1 != isLeg1 ||
        oldDelegate.isDarkMap != isDarkMap ||
        oldDelegate.isMoving != isMoving;
  }
}
