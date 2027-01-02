import 'dart:async';
import 'package:flutter/material.dart';
import 'package:core_map/core_map.dart';
import 'package:core_network/core_network.dart';
import 'package:core_ui/core_ui.dart';

/// Bottom sheet cho phép khách hàng tự nhập bất kỳ địa chỉ nào (Goong Places Autocomplete + Geocoding)
/// hoặc chọn nhanh từ các địa điểm phổ biến tại TP.HCM.
class PlaceSearchSheet extends StatefulWidget {
  static double? _lastDeviceGpsLat;
  static double? _lastDeviceGpsLng;
  static double? _lastDropoffLat;
  static double? _lastDropoffLng;

  /// Ghi nhận tọa độ điểm trả sau khi khách hoàn thành chuyến đi để "Vị trí hiện tại"
  /// cập nhật ngay sang điểm đến thay vì giữ GPS tĩnh của Simulator ở điểm xuất phát.
  static void recordCompletedDropoff(double lat, double lng) {
    _lastDropoffLat = lat;
    _lastDropoffLng = lng;
  }

  final String title;
  final String hintText;
  final Color accentColor;
  final IconData pinIcon;
  final String initialQuery;
  final MapApi mapApi;
  final bool showCurrentLocation;

  const PlaceSearchSheet({
    super.key,
    required this.title,
    required this.hintText,
    required this.accentColor,
    required this.pinIcon,
    required this.mapApi,
    this.initialQuery = '',
    this.showCurrentLocation = false,
  });

  static Future<PresetLocation?> show(
    BuildContext context, {
    required String title,
    required String hintText,
    required Color accentColor,
    required IconData pinIcon,
    required MapApi mapApi,
    String initialQuery = '',
    bool showCurrentLocation = false,
  }) {
    return showModalBottomSheet<PresetLocation>(
      context: context,
      isScrollControlled: true,
      backgroundColor: Colors.transparent,
      builder: (_) => PlaceSearchSheet(
        title: title,
        hintText: hintText,
        accentColor: accentColor,
        pinIcon: pinIcon,
        mapApi: mapApi,
        initialQuery: initialQuery,
        showCurrentLocation: showCurrentLocation,
      ),
    );
  }

  @override
  State<PlaceSearchSheet> createState() => _PlaceSearchSheetState();
}

class _PlaceSearchSheetState extends State<PlaceSearchSheet> {
  late final TextEditingController _controller;
  Timer? _debounce;

  List<PlacePredictionModel> _predictions = [];
  bool _isSearching = false;
  bool _isGeocoding = false;
  bool _isLocatingGps = false;
  String? _errorText;

  @override
  void initState() {
    super.initState();
    _controller = TextEditingController(text: widget.initialQuery);
  }

  @override
  void dispose() {
    _debounce?.cancel();
    _controller.dispose();
    super.dispose();
  }

  void _onQueryChanged(String value) {
    _debounce?.cancel();
    final trimmed = value.trim();

    if (trimmed.isEmpty) {
      setState(() {
        _predictions = [];
        _isSearching = false;
        _errorText = null;
      });
      return;
    }

    setState(() {
      _isSearching = true;
      _errorText = null;
    });

    _debounce = Timer(const Duration(milliseconds: 350), () async {
      try {
        final results = await widget.mapApi.autocomplete(
          trimmed,
          lat: 10.776530,
          lng: 106.700981,
        );
        if (!mounted) return;
        setState(() {
          _predictions = results;
          _isSearching = false;
        });
      } catch (e) {
        if (!mounted) return;
        // Fallback lọc cục bộ từ danh sách preset nếu mạng/backend tạm lỗi
        final lower = trimmed.toLowerCase();
        final localMatches = PresetLocation.all
            .where((p) =>
                p.title.toLowerCase().contains(lower) ||
                p.address.toLowerCase().contains(lower))
            .map((p) => PlacePredictionModel(
                  placeId: p.id,
                  description: p.address,
                  mainText: p.title,
                  secondaryText: p.address,
                  lat: p.lat,
                  lng: p.lng,
                ))
            .toList();
        setState(() {
          _predictions = localMatches;
          _isSearching = false;
        });
      }
    });
  }

  Future<void> _selectPrediction(PlacePredictionModel prediction) async {
    if (_isGeocoding) return;

    // Nếu đã có sẵn tọa độ (từ preset fallback) thì trả về ngay
    if (prediction.lat != null && prediction.lng != null) {
      Navigator.of(context).pop(
        PresetLocation(
          id: prediction.placeId.isNotEmpty
              ? prediction.placeId
              : 'custom_${DateTime.now().millisecondsSinceEpoch}',
          title: prediction.mainText.isNotEmpty ? prediction.mainText : prediction.description,
          address: prediction.description.isNotEmpty ? prediction.description : prediction.mainText,
          lat: prediction.lat!,
          lng: prediction.lng!,
        ),
      );
      return;
    }

    await _geocodeAndReturn(
      query: prediction.description.isNotEmpty ? prediction.description : prediction.mainText,
      preferredTitle: prediction.mainText,
      placeId: prediction.placeId,
    );
  }

  bool _coordsDifferSignificantly(double lat1, double lng1, double lat2, double lng2) {
    // ~30m threshold in degrees (~0.0003 deg)
    return (lat1 - lat2).abs() > 0.0003 || (lng1 - lng2).abs() > 0.0003;
  }

  Future<void> _useCurrentLocation() async {
    if (_isLocatingGps || _isGeocoding) return;

    setState(() {
      _isLocatingGps = true;
      _errorText = null;
    });

    try {
      // 1. Đọc song song vị trí đồng bộ trên Backend (được cập nhật khi hoàn thành chuyến đi / Swagger)
      //    và GPS hiện tại của thiết bị (iPhone thật / Simulator).
      CurrentCoordinates? backendCoords;
      String backendSource = '';
      try {
        final res = await widget.mapApi.apiClient.dio.get('/trips/customer/location');
        final data = res.data is Map<String, dynamic> ? res.data['data'] : null;
        if (data is Map<String, dynamic>) {
          final lat = double.tryParse(data['lat']?.toString() ?? '');
          final lng = double.tryParse(data['lng']?.toString() ?? '');
          backendSource = (data['source'] ?? '').toString().toUpperCase();
          if (lat != null && lng != null) {
            backendCoords = CurrentCoordinates(lat: lat, lng: lng);
          }
        }
      } catch (_) {}

      CurrentCoordinates? deviceCoords;
      Object? gpsError;
      try {
        deviceCoords = await LocationService.getCurrentCoordinates();
      } catch (e) {
        gpsError = e;
      }

      // Kiểm tra người dùng có thực sự di chuyển GPS thiết bị (Simulator/Device Hub) so với lần trước không
      final bool deviceActuallyMoved = deviceCoords != null &&
          PlaceSearchSheet._lastDeviceGpsLat != null &&
          PlaceSearchSheet._lastDeviceGpsLng != null &&
          _coordsDifferSignificantly(
            deviceCoords.lat,
            deviceCoords.lng,
            PlaceSearchSheet._lastDeviceGpsLat!,
            PlaceSearchSheet._lastDeviceGpsLng!,
          );

      if (deviceCoords != null) {
        PlaceSearchSheet._lastDeviceGpsLat = deviceCoords.lat;
        PlaceSearchSheet._lastDeviceGpsLng = deviceCoords.lng;
      }

      CurrentCoordinates? coords;
      if (deviceActuallyMoved) {
        // Người dùng vừa đổi vị trí GPS thật/Simulator -> ưu tiên GPS mới và đồng bộ lên Backend
        PlaceSearchSheet._lastDropoffLat = null;
        PlaceSearchSheet._lastDropoffLng = null;
        coords = deviceCoords;
        widget.mapApi.apiClient.dio.post(
          '/trips/customer/location',
          data: {'lat': coords.lat, 'lng': coords.lng},
        ).then<void>((_) {}, onError: (_) {});
      } else if (backendCoords != null &&
          (backendSource == 'TRIP_DROPOFF' ||
              deviceCoords == null ||
              _coordsDifferSignificantly(
                backendCoords.lat,
                backendCoords.lng,
                deviceCoords.lat,
                deviceCoords.lng,
              ))) {
        // Sau khi hoàn thành chuyến đi (hoặc cập nhật qua Backend), ưu tiên tọa độ điểm trả mới nhất
        coords = backendCoords;
      } else if (PlaceSearchSheet._lastDropoffLat != null && PlaceSearchSheet._lastDropoffLng != null) {
        coords = CurrentCoordinates(
          lat: PlaceSearchSheet._lastDropoffLat!,
          lng: PlaceSearchSheet._lastDropoffLng!,
        );
      } else if (deviceCoords != null) {
        coords = deviceCoords;
        widget.mapApi.apiClient.dio.post(
          '/trips/customer/location',
          data: {'lat': coords.lat, 'lng': coords.lng},
        ).then<void>((_) {}, onError: (_) {});
      }

      if (coords == null) {
        throw gpsError ?? Exception('Không thể xác định vị trí hiện tại.');
      }
      if (!mounted) return;

      String address =
          'Vị trí hiện tại (${coords.lat.toStringAsFixed(5)}, ${coords.lng.toStringAsFixed(5)})';
      String title = 'Vị trí hiện tại';
      String placeId = 'gps_current_${DateTime.now().millisecondsSinceEpoch}';

      try {
        final rev = await widget.mapApi.reverseGeocode(coords.lat, coords.lng);
        if (rev != null && rev.formattedAddress.isNotEmpty) {
          address = rev.formattedAddress;
          final shortTitle = rev.formattedAddress.split(',').first.trim();
          if (shortTitle.isNotEmpty) {
            title = shortTitle;
          }
          if (rev.placeId.isNotEmpty) {
            placeId = rev.placeId;
          }
        }
      } catch (_) {
        // Fallback giữ nguyên tọa độ nếu reverse-geocode tạm lỗi mạng
      }

      if (!mounted) return;
      Navigator.of(context).pop(
        PresetLocation(
          id: placeId,
          title: title,
          address: address,
          lat: coords.lat,
          lng: coords.lng,
        ),
      );
    } catch (e) {
      if (!mounted) return;
      setState(() {
        _isLocatingGps = false;
        _errorText = ApiClient.extractErrorMessage(e);
      });
    }
  }

  Future<void> _submitTypedAddress() async {
    final query = _controller.text.trim();
    if (query.isEmpty || _isGeocoding) return;
    await _geocodeAndReturn(query: query);
  }

  Future<void> _geocodeAndReturn({
    required String query,
    String? preferredTitle,
    String? placeId,
  }) async {
    setState(() {
      _isGeocoding = true;
      _errorText = null;
    });

    try {
      final geo = await widget.mapApi.geocode(query);
      if (!mounted) return;

      if (geo != null && (geo.lat != 0.0 || geo.lng != 0.0)) {
        final formatted = geo.formattedAddress.isNotEmpty ? geo.formattedAddress : query;
        final title = (preferredTitle != null && preferredTitle.isNotEmpty)
            ? preferredTitle
            : formatted.split(',').first.trim();

        Navigator.of(context).pop(
          PresetLocation(
            id: (placeId != null && placeId.isNotEmpty)
                ? placeId
                : (geo.placeId.isNotEmpty
                    ? geo.placeId
                    : 'geo_${DateTime.now().millisecondsSinceEpoch}'),
            title: title.isNotEmpty ? title : query,
            address: formatted,
            lat: geo.lat,
            lng: geo.lng,
          ),
        );
        return;
      }

      setState(() {
        _isGeocoding = false;
        _errorText = 'Không tìm thấy tọa độ cho địa chỉ "$query". Vui lòng nhập cụ thể hơn.';
      });
    } catch (e) {
      if (!mounted) return;
      setState(() {
        _isGeocoding = false;
        _errorText = ApiClient.extractErrorMessage(e);
      });
    }
  }

  @override
  Widget build(BuildContext context) {
    final bottomInset = MediaQuery.of(context).viewInsets.bottom;
    final sheetHeight = MediaQuery.of(context).size.height * 0.85;
    final hasQuery = _controller.text.trim().isNotEmpty;

    return Container(
      height: sheetHeight,
      padding: EdgeInsets.only(bottom: bottomInset),
      decoration: const BoxDecoration(
        color: GreenColors.surfaceDark,
        borderRadius: BorderRadius.vertical(top: Radius.circular(24)),
      ),
      child: SafeArea(
        top: false,
        child: Column(
          crossAxisAlignment: CrossAxisAlignment.stretch,
          children: [
            const SizedBox(height: 10),
            Center(
              child: Container(
                width: 44,
                height: 4,
                decoration: BoxDecoration(
                  color: Colors.white24,
                  borderRadius: BorderRadius.circular(2),
                ),
              ),
            ),
            const SizedBox(height: 14),

            // Header
            Padding(
              padding: const EdgeInsets.symmetric(horizontal: 20),
              child: Row(
                children: [
                  Icon(widget.pinIcon, color: widget.accentColor, size: 22),
                  const SizedBox(width: 10),
                  Expanded(
                    child: Text(
                      widget.title,
                      style: const TextStyle(
                        fontSize: 16,
                        fontWeight: FontWeight.bold,
                        color: Colors.white,
                      ),
                    ),
                  ),
                  IconButton(
                    icon: const Icon(Icons.close, color: Colors.white60),
                    onPressed: () => Navigator.of(context).pop(),
                  ),
                ],
              ),
            ),

            // Search Input Box
            Padding(
              padding: const EdgeInsets.fromLTRB(20, 8, 20, 12),
              child: TextField(
                controller: _controller,
                autofocus: true,
                textInputAction: TextInputAction.search,
                style: const TextStyle(color: Colors.white, fontSize: 14),
                onChanged: _onQueryChanged,
                onSubmitted: (_) => _submitTypedAddress(),
                decoration: InputDecoration(
                  hintText: widget.hintText,
                  hintStyle: const TextStyle(color: Colors.white38, fontSize: 14),
                  prefixIcon: Icon(Icons.search_rounded, color: widget.accentColor),
                  suffixIcon: _isSearching || _isGeocoding
                      ? const Padding(
                          padding: EdgeInsets.all(12),
                          child: SizedBox(
                            width: 18,
                            height: 18,
                            child: CircularProgressIndicator(
                              strokeWidth: 2,
                              color: GreenColors.primaryEmerald,
                            ),
                          ),
                        )
                      : (hasQuery
                          ? IconButton(
                              icon: const Icon(Icons.clear, color: Colors.white54, size: 18),
                              onPressed: () {
                                _controller.clear();
                                _onQueryChanged('');
                              },
                            )
                          : null),
                  filled: true,
                  fillColor: GreenColors.cardDark,
                  contentPadding: const EdgeInsets.symmetric(horizontal: 14, vertical: 14),
                  border: OutlineInputBorder(
                    borderRadius: BorderRadius.circular(14),
                    borderSide: BorderSide(color: widget.accentColor.withValues(alpha: 0.4)),
                  ),
                  enabledBorder: OutlineInputBorder(
                    borderRadius: BorderRadius.circular(14),
                    borderSide: const BorderSide(color: GreenColors.cardBorder),
                  ),
                  focusedBorder: OutlineInputBorder(
                    borderRadius: BorderRadius.circular(14),
                    borderSide: BorderSide(color: widget.accentColor, width: 1.5),
                  ),
                ),
              ),
            ),

            if (_errorText != null)
              Padding(
                padding: const EdgeInsets.fromLTRB(20, 0, 20, 10),
                child: Text(
                  _errorText!,
                  style: const TextStyle(color: GreenColors.errorRed, fontSize: 12),
                ),
              ),

            // Nút dùng vị trí GPS hiện tại (chỉ hiển thị khi chọn Điểm đón)
            if (widget.showCurrentLocation)
              Padding(
                padding: const EdgeInsets.fromLTRB(20, 0, 20, 10),
                child: InkWell(
                  onTap: (_isLocatingGps || _isGeocoding) ? null : _useCurrentLocation,
                  borderRadius: BorderRadius.circular(14),
                  child: Container(
                    padding: const EdgeInsets.symmetric(horizontal: 14, vertical: 12),
                    decoration: BoxDecoration(
                      color: GreenColors.primaryEmerald.withValues(alpha: 0.14),
                      borderRadius: BorderRadius.circular(14),
                      border: Border.all(color: GreenColors.primaryEmerald.withValues(alpha: 0.45)),
                    ),
                    child: Row(
                      children: [
                        Container(
                          padding: const EdgeInsets.all(8),
                          decoration: BoxDecoration(
                            color: GreenColors.primaryEmerald.withValues(alpha: 0.2),
                            shape: BoxShape.circle,
                          ),
                          child: _isLocatingGps
                              ? const SizedBox(
                                  width: 16,
                                  height: 16,
                                  child: CircularProgressIndicator(
                                    strokeWidth: 2,
                                    color: GreenColors.primaryEmerald,
                                  ),
                                )
                              : const Icon(
                                  Icons.my_location_rounded,
                                  color: GreenColors.primaryEmerald,
                                  size: 18,
                                ),
                        ),
                        const SizedBox(width: 12),
                        Expanded(
                          child: Column(
                            crossAxisAlignment: CrossAxisAlignment.start,
                            children: [
                              Text(
                                _isLocatingGps ? 'Đang định vị GPS hiện tại...' : 'Vị trí hiện tại của tôi',
                                style: const TextStyle(
                                  color: GreenColors.primaryEmerald,
                                  fontWeight: FontWeight.bold,
                                  fontSize: 14,
                                ),
                              ),
                              const SizedBox(height: 2),
                              const Text(
                                'Tự động lấy tọa độ GPS & đổi thành địa chỉ đón',
                                maxLines: 1,
                                overflow: TextOverflow.ellipsis,
                                style: TextStyle(color: Colors.white60, fontSize: 11),
                              ),
                            ],
                          ),
                        ),
                        const Icon(
                          Icons.chevron_right_rounded,
                          color: GreenColors.primaryEmerald,
                          size: 20,
                        ),
                      ],
                    ),
                  ),
                ),
              ),

            // Direct submit typed address tile
            if (hasQuery)
              Padding(
                padding: const EdgeInsets.fromLTRB(20, 0, 20, 8),
                child: InkWell(
                  onTap: _isGeocoding ? null : _submitTypedAddress,
                  borderRadius: BorderRadius.circular(12),
                  child: Container(
                    padding: const EdgeInsets.symmetric(horizontal: 14, vertical: 12),
                    decoration: BoxDecoration(
                      color: widget.accentColor.withValues(alpha: 0.12),
                      borderRadius: BorderRadius.circular(12),
                      border: Border.all(color: widget.accentColor.withValues(alpha: 0.35)),
                    ),
                    child: Row(
                      children: [
                        Icon(Icons.my_location_rounded, color: widget.accentColor, size: 18),
                        const SizedBox(width: 10),
                        Expanded(
                          child: Text(
                            'Tìm và chọn: "${_controller.text.trim()}"',
                            maxLines: 1,
                            overflow: TextOverflow.ellipsis,
                            style: TextStyle(
                              color: widget.accentColor,
                              fontWeight: FontWeight.w600,
                              fontSize: 13,
                            ),
                          ),
                        ),
                        Icon(Icons.arrow_forward_ios_rounded, color: widget.accentColor, size: 14),
                      ],
                    ),
                  ),
                ),
              ),

            // Results or Quick Presets
            Expanded(
              child: hasQuery
                  ? (_predictions.isEmpty && !_isSearching
                      ? const Center(
                          child: Padding(
                            padding: EdgeInsets.all(24),
                            child: Text(
                              'Không có gợi ý tự động.\nNhấn dòng trên hoặc Enter để định vị trực tiếp địa chỉ bạn nhập.',
                              textAlign: TextAlign.center,
                              style: TextStyle(color: Colors.white54, fontSize: 13),
                            ),
                          ),
                        )
                      : ListView.separated(
                          padding: const EdgeInsets.symmetric(horizontal: 16, vertical: 4),
                          itemCount: _predictions.length,
                          separatorBuilder: (_, __) => const Divider(height: 1, color: Colors.white10),
                          itemBuilder: (context, index) {
                            final item = _predictions[index];
                            return ListTile(
                              enabled: !_isGeocoding,
                              leading: Container(
                                padding: const EdgeInsets.all(8),
                                decoration: BoxDecoration(
                                  color: Colors.white10,
                                  borderRadius: BorderRadius.circular(10),
                                ),
                                child: Icon(Icons.location_on_outlined, color: widget.accentColor, size: 18),
                              ),
                              title: Text(
                                item.mainText,
                                maxLines: 1,
                                overflow: TextOverflow.ellipsis,
                                style: const TextStyle(
                                  color: Colors.white,
                                  fontSize: 14,
                                  fontWeight: FontWeight.w600,
                                ),
                              ),
                              subtitle: Text(
                                item.secondaryText.isNotEmpty ? item.secondaryText : item.description,
                                maxLines: 2,
                                overflow: TextOverflow.ellipsis,
                                style: const TextStyle(color: GreenColors.textSecondary, fontSize: 12),
                              ),
                              onTap: () => _selectPrediction(item),
                            );
                          },
                        ))
                  : ListView(
                      padding: const EdgeInsets.symmetric(horizontal: 16, vertical: 4),
                      children: [
                        const Padding(
                          padding: EdgeInsets.fromLTRB(8, 4, 8, 8),
                          child: Text(
                            'ĐỊA ĐIỂM PHỔ BIẾN GỢI Ý NHANH',
                            style: TextStyle(
                              fontSize: 11,
                              fontWeight: FontWeight.bold,
                              color: Colors.white54,
                              letterSpacing: 0.5,
                            ),
                          ),
                        ),
                        ...PresetLocation.all.map(
                          (loc) => ListTile(
                            leading: Container(
                              padding: const EdgeInsets.all(8),
                              decoration: BoxDecoration(
                                color: Colors.white10,
                                borderRadius: BorderRadius.circular(10),
                              ),
                              child: Icon(Icons.place_rounded, color: widget.accentColor, size: 18),
                            ),
                            title: Text(
                              loc.title,
                              maxLines: 1,
                              overflow: TextOverflow.ellipsis,
                              style: const TextStyle(
                                color: Colors.white,
                                fontSize: 14,
                                fontWeight: FontWeight.w600,
                              ),
                            ),
                            subtitle: Text(
                              loc.address,
                              maxLines: 1,
                              overflow: TextOverflow.ellipsis,
                              style: const TextStyle(color: GreenColors.textSecondary, fontSize: 12),
                            ),
                            onTap: () => Navigator.of(context).pop(loc),
                          ),
                        ),
                      ],
                    ),
            ),
          ],
        ),
      ),
    );
  }
}
