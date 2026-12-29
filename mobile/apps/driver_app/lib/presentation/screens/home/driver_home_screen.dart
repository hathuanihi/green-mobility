import 'dart:async';
import 'package:core_model/core_model.dart';
import 'package:core_network/core_network.dart';
import 'package:core_ui/core_ui.dart';
import 'package:flutter/material.dart';
import 'package:flutter_bloc/flutter_bloc.dart';
import '../../../data/repositories/driver_repository.dart';
import '../../bloc/auth/auth_cubit.dart';
import '../../bloc/driver/driver_cubit.dart';
import '../../bloc/driver/driver_state.dart';
import '../../services/location_ping_service.dart';
import '../dispatch/ride_dispatch_modal.dart';
import '../kyc/kyc_wizard_screen.dart';
import '../shift/face_verification_modal.dart';
import '../trip/driver_active_trip_screen.dart';
import 'widgets/kyc_banner.dart';
import 'widgets/shift_toggle_card.dart';
import 'widgets/driver_stats_card.dart';
import 'widgets/vehicle_info_card.dart';

class DriverHomeScreen extends StatefulWidget {
  const DriverHomeScreen({super.key});

  @override
  State<DriverHomeScreen> createState() => _DriverHomeScreenState();
}

class _DriverHomeScreenState extends State<DriverHomeScreen> {
  LocationPingService? _locationPingService;
  final StompService _enforcementStomp = StompService();
  StreamSubscription<Map<String, dynamic>>? _enforcementSub;
  StreamSubscription<Map<String, dynamic>>? _userNotifSub;
  String? _subscribedDriverId;
  String? _subscribedUserId;
  bool _enforcementDialogShowing = false;
  late final NotificationApi _notificationApi;
  List<AppNotificationModel> _notifications = [];
  int _unreadNotifCount = 0;
  TripModel? _activeTrip;

  @override
  void initState() {
    super.initState();
    final driverRepo = context.read<DriverRepository>();
    _notificationApi = NotificationApi(apiClient: driverRepo.driverApi.apiClient);
    _locationPingService = LocationPingService(driverRepository: driverRepo);
    _locationPingService!.incomingDispatchNotifier.addListener(_onIncomingDispatchChanged);
    final driverCubit = context.read<DriverCubit>();
    if (driverCubit.state is DriverLoaded) {
      final loaded = (driverCubit.state as DriverLoaded).profile;
      _ensureEnforcementSubscribed(loaded.driverId, loaded.userId);
    }
    driverCubit.loadProfile();
    _loadActiveTrip();
    _loadNotifications();
  }

  Future<void> _loadActiveTrip() async {
    try {
      final driverRepo = context.read<DriverRepository>();
      final current = await driverRepo.getCurrentTrip();
      if (!mounted) return;
      final isOngoing = current != null &&
          (current.status == TripStatus.matched ||
              current.status == TripStatus.driverArriving ||
              current.status == TripStatus.arrived ||
              current.status == TripStatus.inTrip);
      setState(() {
        _activeTrip = isOngoing ? current : null;
      });
    } catch (_) {
      // Ignore transient error when checking active trip
    }
  }

  Future<void> _openActiveTripScreen(DriverTripModel trip) async {
    final driverRepo = context.read<DriverRepository>();
    await Navigator.of(context).push(
      MaterialPageRoute(
        builder: (_) => DriverActiveTripScreen(
          initialTrip: trip,
          driverRepository: driverRepo,
        ),
      ),
    );
    if (!mounted) return;
    await _loadActiveTrip();
    context.read<DriverCubit>().loadProfile();
  }

  DriverTripModel _toDriverTripModel(TripModel trip) {
    final fare = trip.finalAmountVnd > 0 ? trip.finalAmountVnd : trip.fareAmountVnd;
    return DriverTripModel(
      tripId: trip.tripId,
      tripCode: trip.tripCode,
      status: trip.status,
      customerName: 'Hành khách Green Mobility',
      customerPhone: '',
      pickupAddress: trip.pickupAddress,
      pickupLat: trip.pickupLat,
      pickupLng: trip.pickupLng,
      dropoffAddress: trip.dropoffAddress,
      dropoffLat: trip.dropoffLat,
      dropoffLng: trip.dropoffLng,
      estimatedDistanceKm: trip.estimatedDistanceKm,
      netIncomeVnd: fare * 0.8,
      co2SavedGrams: trip.co2SavedGrams,
      matchedAt: trip.matchedAt,
    );
  }

  @override
  void dispose() {
    _enforcementSub?.cancel();
    _userNotifSub?.cancel();
    _enforcementStomp.disconnect();
    _locationPingService?.incomingDispatchNotifier.removeListener(_onIncomingDispatchChanged);
    _locationPingService?.dispose();
    super.dispose();
  }

  Future<void> _loadNotifications() async {
    try {
      final feed = await _notificationApi.fetchFeed();
      if (!mounted) return;
      setState(() {
        _notifications = feed.items;
        _unreadNotifCount = feed.unreadCount;
      });
    } catch (_) {}
  }

  Future<void> _openNotificationInbox() async {
    await _loadNotifications();
    if (!mounted) return;
    await NotificationInboxSheet.show(
      context,
      items: _notifications
          .map((n) => NotificationTileData(
                id: n.id,
                type: n.type,
                title: n.title,
                body: n.body,
                read: n.read,
                createdAt: n.createdAt,
              ))
          .toList(),
      onMarkAllRead: () async {
        await _notificationApi.markAllRead();
        if (mounted) {
          setState(() {
            _notifications = _notifications.map((e) => e.copyWith(read: true)).toList();
            _unreadNotifCount = 0;
          });
        }
      },
      onMarkRead: (id) async {
        await _notificationApi.markRead(id);
        if (mounted) {
          setState(() {
            _notifications = _notifications
                .map((e) => e.id == id ? e.copyWith(read: true) : e)
                .toList();
            _unreadNotifCount = _notifications.where((e) => !e.read).length;
          });
        }
      },
    );
  }

  Future<void> _ensureEnforcementSubscribed(String? driverId, [String? userId]) async {
    try {
      final apiClient = context.read<DriverRepository>().driverApi.apiClient;
      final token = await apiClient.tokenStorage.getToken();
      if (token == null || token.isEmpty || !mounted) return;
      _enforcementStomp.connect(ApiClient.defaultWsUrl, token);

      if (driverId != null && driverId.isNotEmpty && _subscribedDriverId != driverId) {
        _subscribedDriverId = driverId;
        await _enforcementSub?.cancel();
        _enforcementSub = _enforcementStomp
            .subscribe('/topic/driver-enforcement/$driverId')
            .listen((data) {
          if (!mounted) return;
          _handleEnforcementEvent(data);
        });
      }

      if (userId != null && userId.isNotEmpty && _subscribedUserId != userId) {
        _subscribedUserId = userId;
        await _userNotifSub?.cancel();
        _userNotifSub = _enforcementStomp
            .subscribe('/topic/user-notifications/$userId')
            .listen((data) {
          if (!mounted) return;
          final item = AppNotificationModel.fromJson(data);
          setState(() {
            _notifications = [item, ..._notifications.where((e) => e.id != item.id)];
            _unreadNotifCount++;
          });
          if (item.type == 'KYC_APPROVED' || item.type == 'KYC_REJECTED') {
            context.read<DriverCubit>().loadProfile();
          }
          // Tránh trùng popup đỏ khi đang bật dialog chế tài ACCOUNT_LOCKED
          if (!item.type.startsWith('FRAUD_ENFORCEMENT')) {
            IosPushNotificationBanner.show(
              context,
              title: item.title,
              body: item.body,
              type: item.type,
              onTap: _openNotificationInbox,
            );
          }
        });
      }
    } catch (_) {}
  }

  void _handleEnforcementEvent(Map<String, dynamic> data) {
    final action = (data['action'] ?? '').toString().toUpperCase();
    final title = (data['title'] ?? 'Thông báo từ Quản trị viên').toString();
    final message = (data['message'] ?? '').toString();

    if (action == 'FORCE_OFFLINE' || action == 'ACCOUNT_LOCKED') {
      _locationPingService?.stop();
      if (mounted) {
        context.read<DriverCubit>().updateShiftLocally(false);
      }
    }

    if (_enforcementDialogShowing || !mounted) return;
    _enforcementDialogShowing = true;

    final isLocked = action == 'ACCOUNT_LOCKED';
    final isWarning = action == 'WARNING';
    final isUnfrozen = action == 'WALLET_UNFROZEN';
    final Color accent = isLocked
        ? GreenColors.errorRed
        : isUnfrozen
            ? GreenColors.primaryEmerald
            : isWarning
                ? GreenColors.accentGold
                : Colors.orangeAccent;
    final IconData icon = isLocked
        ? Icons.lock_person_rounded
        : isUnfrozen
            ? Icons.lock_open_rounded
            : action == 'WALLET_FROZEN'
                ? Icons.ac_unit_rounded
                : action == 'FORCE_OFFLINE'
                    ? Icons.power_settings_new_rounded
                    : Icons.warning_amber_rounded;

    showDialog(
      context: context,
      barrierDismissible: !isLocked,
      builder: (ctx) => AlertDialog(
        backgroundColor: GreenColors.surfaceDark,
        shape: RoundedRectangleBorder(
          borderRadius: BorderRadius.circular(20),
          side: BorderSide(color: accent.withValues(alpha: 0.5)),
        ),
        title: Row(
          children: [
            Icon(icon, color: accent, size: 24),
            const SizedBox(width: 10),
            Expanded(
              child: Text(
                title,
                style: TextStyle(color: accent, fontSize: 16, fontWeight: FontWeight.bold),
              ),
            ),
          ],
        ),
        content: Text(
          message.isNotEmpty ? message : 'Hệ thống đã áp dụng biện pháp xử lý an toàn lên tài khoản của bạn.',
          style: const TextStyle(color: Colors.white70, fontSize: 13.5, height: 1.45),
        ),
        actions: [
          ElevatedButton(
            onPressed: () {
              Navigator.of(ctx).pop();
              if (isLocked && mounted) {
                context.read<AuthCubit>().logout();
              }
            },
            style: ElevatedButton.styleFrom(
              backgroundColor: accent,
              foregroundColor: isLocked ? Colors.white : GreenColors.backgroundDark,
              shape: RoundedRectangleBorder(borderRadius: BorderRadius.circular(12)),
            ),
            child: Text(
              isLocked ? 'Đã hiểu (Đăng xuất)' : 'Đã hiểu',
              style: const TextStyle(fontWeight: FontWeight.bold),
            ),
          ),
        ],
      ),
    ).whenComplete(() {
      _enforcementDialogShowing = false;
    });
  }

  void _openKycWizard(DriverProfile? profile) {
    Navigator.of(context).push(
      MaterialPageRoute(
        builder: (_) => KycWizardScreen(initialProfile: profile),
      ),
    );
  }

  Future<void> _handleToggleShift(bool targetState, DriverProfile profile) async {
    if (targetState) {
      // Need face verification modal
      final passed = await Navigator.of(context).push<bool>(
        MaterialPageRoute(
          builder: (_) => FaceVerificationModal(driverName: profile.fullName),
          fullscreenDialog: true,
        ),
      );

      if (passed == true && mounted) {
        context.read<DriverCubit>().updateShiftLocally(true);
        _locationPingService?.start();
        ScaffoldMessenger.of(context).showSnackBar(
          const SnackBar(
            content: Text('Xác thực sinh trắc học thành công! Bạn đã TRỰC TUYẾN và đang phát GPS.'),
            backgroundColor: GreenColors.primaryEmerald,
          ),
        );
      }
    } else {
      // Turn shift off
      try {
        await context.read<DriverRepository>().endShift();
        if (mounted) {
          context.read<DriverCubit>().updateShiftLocally(false);
          _locationPingService?.stop();
          ScaffoldMessenger.of(context).showSnackBar(
            const SnackBar(
              content: Text('Đã tắt ca làm việc (Ngoại tuyến). Dừng phát tín hiệu GPS và đã xóa vị trí khỏi hệ thống.'),
              backgroundColor: Colors.white24,
            ),
          );
        }
      } catch (e) {
        if (mounted) {
          ScaffoldMessenger.of(context).showSnackBar(
            SnackBar(
              content: Text(e.toString().replaceAll('Exception: ', '')),
              backgroundColor: GreenColors.errorRed,
            ),
          );
        }
        await _loadActiveTrip();
      }
    }
  }

  Future<void> _onIncomingDispatchChanged() async {
    final dispatch = _locationPingService?.incomingDispatchNotifier.value;
    if (dispatch == null || !mounted) return;

    _locationPingService?.setDispatchModalShowing(true);
    final driverRepo = context.read<DriverRepository>();

    final acceptedTrip = await RideDispatchModal.show(
      context,
      dispatch: dispatch,
      driverRepository: driverRepo,
    );

    _locationPingService?.clearIncomingDispatch();
    _locationPingService?.setDispatchModalShowing(false);

    if (acceptedTrip != null && mounted) {
      await _openActiveTripScreen(acceptedTrip);
    }
  }

  Widget _buildActiveTripResumeBanner(TripModel trip) {
    return GestureDetector(
      onTap: () => _openActiveTripScreen(_toDriverTripModel(trip)),
      child: Container(
        margin: const EdgeInsets.only(bottom: 16),
        padding: const EdgeInsets.all(16),
        decoration: BoxDecoration(
          gradient: const LinearGradient(
            colors: [Color(0xFF065F46), Color(0xFF0F766E)],
            begin: Alignment.topLeft,
            end: Alignment.bottomRight,
          ),
          borderRadius: BorderRadius.circular(18),
          border: Border.all(color: GreenColors.primaryEmerald, width: 1.5),
          boxShadow: [
            BoxShadow(
              color: GreenColors.primaryEmerald.withValues(alpha: 0.25),
              blurRadius: 14,
              offset: const Offset(0, 4),
            ),
          ],
        ),
        child: Column(
          crossAxisAlignment: CrossAxisAlignment.start,
          children: [
            Row(
              children: [
                Container(
                  padding: const EdgeInsets.all(8),
                  decoration: BoxDecoration(
                    color: Colors.white.withValues(alpha: 0.15),
                    borderRadius: BorderRadius.circular(10),
                  ),
                  child: const Icon(Icons.navigation_rounded, color: Colors.white, size: 20),
                ),
                const SizedBox(width: 10),
                Expanded(
                  child: Column(
                    crossAxisAlignment: CrossAxisAlignment.start,
                    children: [
                      Text(
                        'CUỐC XE ĐANG THỰC HIỆN • #${trip.tripCode}',
                        maxLines: 1,
                        overflow: TextOverflow.ellipsis,
                        style: const TextStyle(
                          fontSize: 12,
                          fontWeight: FontWeight.w800,
                          color: Color(0xFFA7F3D0),
                          letterSpacing: 0.4,
                        ),
                      ),
                      const SizedBox(height: 2),
                      Text(
                        'Trạng thái: ${TripStatus.getLabel(trip.status)}',
                        style: const TextStyle(fontSize: 12, color: Colors.white, fontWeight: FontWeight.w600),
                      ),
                    ],
                  ),
                ),
                Container(
                  padding: const EdgeInsets.symmetric(horizontal: 10, vertical: 6),
                  decoration: BoxDecoration(
                    color: GreenColors.primaryEmerald,
                    borderRadius: BorderRadius.circular(10),
                  ),
                  child: const Row(
                    mainAxisSize: MainAxisSize.min,
                    children: [
                      Text(
                        'Tiếp tục',
                        style: TextStyle(
                          fontSize: 12,
                          fontWeight: FontWeight.w900,
                          color: GreenColors.backgroundDark,
                        ),
                      ),
                      SizedBox(width: 4),
                      Icon(Icons.arrow_forward_rounded, size: 15, color: GreenColors.backgroundDark),
                    ],
                  ),
                ),
              ],
            ),
            const SizedBox(height: 10),
            Row(
              children: [
                const Icon(Icons.radio_button_checked, size: 14, color: Color(0xFFA7F3D0)),
                const SizedBox(width: 6),
                Expanded(
                  child: Text(
                    trip.pickupAddress,
                    maxLines: 1,
                    overflow: TextOverflow.ellipsis,
                    style: const TextStyle(fontSize: 12, color: Colors.white),
                  ),
                ),
              ],
            ),
            const SizedBox(height: 4),
            Row(
              children: [
                const Icon(Icons.location_on, size: 14, color: GreenColors.electricCyan),
                const SizedBox(width: 6),
                Expanded(
                  child: Text(
                    trip.dropoffAddress,
                    maxLines: 1,
                    overflow: TextOverflow.ellipsis,
                    style: const TextStyle(fontSize: 12, color: Colors.white70),
                  ),
                ),
              ],
            ),
          ],
        ),
      ),
    );
  }


  @override
  Widget build(BuildContext context) {
    return BlocConsumer<DriverCubit, DriverState>(
      listener: (context, state) {
        if (state is DriverLoaded) {
          _ensureEnforcementSubscribed(state.profile.driverId, state.profile.userId);
          if (state.profile.isActiveShift && _locationPingService != null && !_locationPingService!.isRunning) {
            _locationPingService!.start();
          }
        }
        if (state is DriverError) {
          ScaffoldMessenger.of(context).showSnackBar(
            SnackBar(
              content: Text(state.message),
              backgroundColor: GreenColors.errorRed,
            ),
          );
        }
      },
      builder: (context, state) {
        DriverProfile? profile;
        if (state is DriverLoaded) {
          profile = state.profile;
        }

        final fullName = profile?.fullName ?? 'Tài xế';
        final kycStatus = profile?.kycStatus ?? KycStatus.notSubmitted;
        final isOnline = profile?.isActiveShift ?? false;

        return Scaffold(
          appBar: AppBar(
            title: Row(
              children: [
                CircleAvatar(
                  radius: 18,
                  backgroundColor: GreenColors.primaryEmerald.withValues(alpha: 0.2),
                  child: Text(
                    fullName.isNotEmpty ? fullName[0].toUpperCase() : 'D',
                    style: const TextStyle(
                      color: GreenColors.primaryEmerald,
                      fontWeight: FontWeight.bold,
                      fontSize: 16,
                    ),
                  ),
                ),
                const SizedBox(width: 12),
                Expanded(
                  child: Column(
                    crossAxisAlignment: CrossAxisAlignment.start,
                    children: [
                      Text(
                        fullName,
                        style: const TextStyle(
                          fontSize: 16,
                          fontWeight: FontWeight.bold,
                          color: Colors.white,
                        ),
                        overflow: TextOverflow.ellipsis,
                      ),
                      Text(
                        profile?.phoneNumber ?? '',
                        style: const TextStyle(fontSize: 11, color: GreenColors.textSecondary),
                      ),
                    ],
                  ),
                ),
              ],
            ),
            actions: [
              NotificationBellButton(
                unreadCount: _unreadNotifCount,
                onPressed: _openNotificationInbox,
              ),
              Padding(
                padding: const EdgeInsets.only(right: 4.0),
                child: StatusBadge(status: kycStatus),
              ),
              IconButton(
                icon: const Icon(Icons.logout_rounded, color: Colors.white60, size: 20),
                tooltip: 'Đăng xuất',
                onPressed: () {
                  context.read<AuthCubit>().logout();
                },
              ),
            ],
          ),
          body: RefreshIndicator(
            onRefresh: () async {
              await context.read<DriverCubit>().loadProfile();
              await _loadActiveTrip();
            },
            color: GreenColors.primaryEmerald,
            backgroundColor: GreenColors.surfaceDark,
            child: SingleChildScrollView(
              physics: const AlwaysScrollableScrollPhysics(),
              padding: const EdgeInsets.all(20.0),
              child: Column(
                crossAxisAlignment: CrossAxisAlignment.start,
                children: [
                  // Active Trip Resume Banner (quay lại cuốc xe đang thực hiện nếu lỡ bấm Back)
                  if (_activeTrip != null) _buildActiveTripResumeBanner(_activeTrip!),

                  // KYC Status Banner
                  KycBanner(
                    kycStatus: kycStatus,
                    rejectionReason: profile?.kycRejectionReason,
                    onOpenKycWizard: () => _openKycWizard(profile),
                  ),
                  const SizedBox(height: 20),

                  // Shift Toggle Card
                  ShiftToggleCard(
                    isOnline: isOnline,
                    kycStatus: kycStatus,
                    onToggleShift: (val) {
                      if (profile != null) {
                        _handleToggleShift(val, profile);
                      }
                    },
                  ),
                  const SizedBox(height: 16),

                  // GPS & Battery Live Ping Status (When Online)
                  if (isOnline && _locationPingService != null) ...[
                    ValueListenableBuilder<DriverLocationPingModel?>(
                      valueListenable: _locationPingService!.lastPingNotifier,
                      builder: (context, ping, _) {
                        return Container(
                          padding: const EdgeInsets.all(16),
                          decoration: BoxDecoration(
                            color: GreenColors.surfaceDark,
                            borderRadius: BorderRadius.circular(16),
                            border: Border.all(color: GreenColors.primaryEmerald.withValues(alpha: 0.3)),
                          ),
                          child: Column(
                            crossAxisAlignment: CrossAxisAlignment.start,
                            children: [
                              const Row(
                                children: [
                                  Icon(Icons.radar, color: GreenColors.primaryEmerald, size: 18),
                                  SizedBox(width: 8),
                                  Text(
                                    'TRẠNG THÁI GPS & PIN TRỰC TUYẾN',
                                    style: TextStyle(fontSize: 11, fontWeight: FontWeight.bold, letterSpacing: 0.5, color: GreenColors.primaryEmerald),
                                  ),
                                ],
                              ),
                              const SizedBox(height: 10),
                              Row(
                                mainAxisAlignment: MainAxisAlignment.spaceBetween,
                                children: [
                                  Column(
                                    crossAxisAlignment: CrossAxisAlignment.start,
                                    children: [
                                      const Text('Tọa độ hiện tại:', style: TextStyle(fontSize: 10, color: Colors.white54)),
                                      const SizedBox(height: 2),
                                      Text(
                                        ping != null ? '${ping.lat.toStringAsFixed(6)}, ${ping.lng.toStringAsFixed(6)}' : 'Chưa có — cập nhật qua Swagger',
                                        style: const TextStyle(fontSize: 12, fontWeight: FontWeight.w600, color: Colors.white),
                                      ),
                                    ],
                                  ),
                                  Row(
                                    children: [
                                      const Icon(Icons.battery_charging_full, color: GreenColors.electricCyan, size: 18),
                                      const SizedBox(width: 4),
                                      Text(
                                        '${ping?.batteryPercent ?? 94}% Pin',
                                        style: const TextStyle(fontSize: 13, fontWeight: FontWeight.bold, color: GreenColors.electricCyan),
                                      ),
                                    ],
                                  ),
                                ],
                              ),
                              const SizedBox(height: 12),
                              Container(
                                width: double.infinity,
                                padding: const EdgeInsets.symmetric(horizontal: 14, vertical: 10),
                                decoration: BoxDecoration(
                                  color: GreenColors.primaryEmerald.withValues(alpha: 0.1),
                                  borderRadius: BorderRadius.circular(12),
                                  border: Border.all(color: GreenColors.primaryEmerald.withValues(alpha: 0.3)),
                                ),
                                child: const Row(
                                  mainAxisAlignment: MainAxisAlignment.center,
                                  children: [
                                    SizedBox(
                                      width: 12,
                                      height: 12,
                                      child: CircularProgressIndicator(
                                        strokeWidth: 2,
                                        valueColor: AlwaysStoppedAnimation<Color>(GreenColors.primaryEmerald),
                                      ),
                                    ),
                                    SizedBox(width: 10),
                                    Flexible(
                                      child: Text(
                                        'Đang sẵn sàng đón khách & chờ điều phối...',
                                        overflow: TextOverflow.ellipsis,
                                        style: TextStyle(
                                          fontSize: 12,
                                          fontWeight: FontWeight.w600,
                                          color: GreenColors.primaryEmerald,
                                        ),
                                      ),
                                    ),
                                  ],
                                ),
                              ),
                            ],
                          ),
                        );
                      },
                    ),
                    const SizedBox(height: 16),
                  ],

                  // Driver Stats Card (CO2 & Rating & Trips)
                  DriverStatsCard(
                    totalCo2SavedKg: profile?.totalCo2SavedKg ?? 0.0,
                    totalTrips: profile?.totalTripsCompleted ?? 0,
                    ratingAvg: profile?.ratingAvg ?? 5.0,
                  ),
                  const SizedBox(height: 20),

                  // Vehicle Specs Card
                  Row(
                    mainAxisAlignment: MainAxisAlignment.spaceBetween,
                    children: [
                      const Text(
                        'Phương tiện xe điện',
                        style: TextStyle(
                          fontSize: 16,
                          fontWeight: FontWeight.bold,
                          color: Colors.white,
                        ),
                      ),
                      if (kycStatus == KycStatus.approved || kycStatus == KycStatus.rejected)
                        TextButton(
                          onPressed: () => _openKycWizard(profile),
                          child: const Text('Cập nhật', style: TextStyle(color: GreenColors.electricCyan)),
                        ),
                    ],
                  ),
                  const SizedBox(height: 8),
                  VehicleInfoCard(
                    vehicle: profile?.vehicle,
                    onEditVehicle: () => _openKycWizard(profile),
                  ),
                  const SizedBox(height: 24),
                ],
              ),
            ),
          ),
        );
      },
    );
  }
}
