import 'dart:async';
import 'package:core_model/core_model.dart';
import 'package:core_network/core_network.dart';
import 'package:core_ui/core_ui.dart';
import 'package:flutter/material.dart';
import 'data/repositories/auth_repository.dart';
import 'data/repositories/trip_repository.dart';
import 'presentation/screens/auth/customer_login_screen.dart';
import 'presentation/screens/booking/ride_booking_screen.dart';
import 'presentation/screens/booking/searching_radar_screen.dart';
import 'presentation/screens/dispute/my_disputes_screen.dart';
import 'presentation/screens/gamification/green_leaderboard_screen.dart';
import 'presentation/screens/payment/payment_screen.dart';
import 'presentation/screens/reports/personal_report_screen.dart';
import 'presentation/screens/trip/customer_active_trip_screen.dart';
import 'presentation/screens/trip/customer_trip_history_screen.dart';
import 'presentation/screens/wallet/eco_store_screen.dart';
import 'presentation/screens/wallet/wallet_screen.dart';

final RouteObserver<ModalRoute<void>> customerRouteObserver = RouteObserver<ModalRoute<void>>();

void main() {
  WidgetsFlutterBinding.ensureInitialized();
  final tokenStorage = TokenStorage();
  final apiClient = ApiClient(tokenStorage: tokenStorage);
  final authRepository = AuthRepository(authApi: AuthApi(apiClient: apiClient), tokenStorage: tokenStorage);
  final tripRepository = TripRepository(tripApi: TripApi(apiClient: apiClient));

  runApp(GreenMobilityCustomerApp(
    tripRepository: tripRepository,
    authRepository: authRepository,
  ));
}

class GreenMobilityCustomerApp extends StatelessWidget {
  final TripRepository? tripRepository;
  final AuthRepository? authRepository;

  const GreenMobilityCustomerApp({super.key, this.tripRepository, this.authRepository});

  @override
  Widget build(BuildContext context) {
    final tokenStorage = TokenStorage();
    final apiClient = ApiClient(tokenStorage: tokenStorage);
    final authRepo = authRepository ?? AuthRepository(authApi: AuthApi(apiClient: apiClient), tokenStorage: tokenStorage);
    final tripRepo = tripRepository ?? TripRepository(tripApi: TripApi(apiClient: apiClient));

    return MaterialApp(
      title: 'Green Mobility - Khách hàng',
      debugShowCheckedModeBanner: false,
      theme: GreenTheme.darkTheme,
      navigatorObservers: [customerRouteObserver],
      home: FutureBuilder<String?>(
        future: authRepo.checkToken(),
        builder: (context, snapshot) {
          if (snapshot.connectionState == ConnectionState.waiting) {
            return const Scaffold(
              backgroundColor: GreenColors.backgroundDark,
              body: Center(child: CircularProgressIndicator(color: GreenColors.primaryEmerald)),
            );
          }
          final token = snapshot.data;
          if (token != null && token.isNotEmpty) {
            return CustomerHomeScreen(tripRepository: tripRepo, authRepository: authRepo);
          }
          return CustomerLoginScreen(authRepository: authRepo, tripRepository: tripRepo);
        },
      ),
    );
  }
}

class CustomerHomeScreen extends StatefulWidget {
  final TripRepository tripRepository;
  final AuthRepository authRepository;

  const CustomerHomeScreen({
    super.key,
    required this.tripRepository,
    required this.authRepository,
  });

  @override
  State<CustomerHomeScreen> createState() => _CustomerHomeScreenState();
}

class _CustomerHomeScreenState extends State<CustomerHomeScreen>
    with WidgetsBindingObserver, RouteAware {
  int _tabIndex = 0;
  int _walletRefreshTick = 0;
  int _ecoStoreRefreshTick = 0;
  int _leaderboardRefreshTick = 0;
  late final WalletApi _walletApi;
  late final IncentiveApi _incentiveApi;
  late final CarbonApi _carbonApi;
  late final GamificationApi _gamificationApi;
  late final ReportApi _reportApi;
  late final NotificationApi _notificationApi;
  final StompService _notifStomp = StompService();
  StreamSubscription<Map<String, dynamic>>? _notifSub;
  String? _subscribedNotifUserId;
  List<AppNotificationModel> _notifications = [];
  int _unreadNotifCount = 0;

  UserCarbonSummaryModel? _carbonSummary;
  IncentiveSummaryModel? _incentiveSummary;
  UserProfile? _profile;
  TripModel? _activeTrip;
  Timer? _activeTripWatchTimer;
  ModalRoute<void>? _subscribedRoute;

  @override
  void initState() {
    super.initState();
    WidgetsBinding.instance.addObserver(this);
    final apiClient = widget.tripRepository.tripApi.apiClient;
    _walletApi = WalletApi(apiClient: apiClient);
    _incentiveApi = IncentiveApi(apiClient: apiClient);
    _carbonApi = CarbonApi(apiClient: apiClient);
    _gamificationApi = GamificationApi(apiClient: apiClient);
    _reportApi = ReportApi(apiClient: apiClient);
    _notificationApi = NotificationApi(apiClient: apiClient);
    _loadDashboard();
    _loadNotifications();
  }

  @override
  void didChangeDependencies() {
    super.didChangeDependencies();
    final route = ModalRoute.of(context);
    if (route != null && route != _subscribedRoute) {
      customerRouteObserver.unsubscribe(this);
      customerRouteObserver.subscribe(this, route);
      _subscribedRoute = route;
    }
  }

  /// Được Flutter gọi tự động MỖI KHI bất kỳ màn hình nào phía trên (kể cả sau nhiều lần pushReplacement:
  /// RideBooking -> SearchingRadar -> CustomerActiveTrip -> Payment -> ImpactReceipt) pop về Home.
  @override
  void didPopNext() {
    _loadDashboard();
  }

  @override
  void dispose() {
    _notifSub?.cancel();
    _notifStomp.disconnect();
    _activeTripWatchTimer?.cancel();
    customerRouteObserver.unsubscribe(this);
    WidgetsBinding.instance.removeObserver(this);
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

  Future<void> _ensureNotificationStompConnected(String? userId) async {
    if (userId == null || userId.isEmpty || _subscribedNotifUserId == userId) return;
    _subscribedNotifUserId = userId;
    try {
      final token = await widget.tripRepository.tripApi.apiClient.tokenStorage.getToken();
      if (token == null || token.isEmpty || !mounted) return;
      _notifStomp.connect(ApiClient.defaultWsUrl, token);
      await _notifSub?.cancel();
      _notifSub = _notifStomp.subscribe('/topic/user-notifications/$userId').listen((data) {
        if (!mounted) return;
        final item = AppNotificationModel.fromJson(data);
        setState(() {
          _notifications = [item, ..._notifications.where((e) => e.id != item.id)];
          _unreadNotifCount++;
        });
        IosPushNotificationBanner.show(
          context,
          title: item.title,
          body: item.body,
          type: item.type,
          onTap: _openNotificationInbox,
        );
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

  void _syncActiveTripWatcher(bool hasActive) {
    if (hasActive) {
      _activeTripWatchTimer ??= Timer.periodic(const Duration(seconds: 4), (_) {
        if (mounted && _activeTrip != null) {
          _loadActiveTrip();
        }
      });
    } else {
      _activeTripWatchTimer?.cancel();
      _activeTripWatchTimer = null;
    }
  }

  @override
  void didChangeAppLifecycleState(AppLifecycleState state) {
    if (state == AppLifecycleState.resumed) {
      _loadActiveTrip();
    }
  }

  Future<void> _loadActiveTrip() async {
    try {
      final current = await widget.tripRepository.getCurrentTrip();
      if (!mounted) return;
      final isOngoing = current != null &&
          (current.status == TripStatus.requested ||
              current.status == TripStatus.searching ||
              current.status == TripStatus.matched ||
              current.status == TripStatus.driverArriving ||
              current.status == TripStatus.arrived ||
              current.status == TripStatus.inTrip);
      setState(() {
        _activeTrip = isOngoing ? current : null;
      });
      _syncActiveTripWatcher(isOngoing);
    } catch (_) {
      // Nếu lỗi kiểm tra và đang không chắc trạng thái, giữ nguyên nhưng vẫn cho watcher thử lại
    }
  }

  Future<void> _loadDashboard() async {
    await _loadActiveTrip();
    try {
      final res = await Future.wait([
        widget.authRepository.authApi.getCurrentUser(),
        _carbonApi.getUserSummary(),
        _incentiveApi.getSummary(),
      ]);
      if (mounted) {
        final profile = res[0] as UserProfile;
        setState(() {
          _profile = profile;
          _carbonSummary = res[1] as UserCarbonSummaryModel;
          _incentiveSummary = res[2] as IncentiveSummaryModel;
        });
        _ensureNotificationStompConnected(profile.id);
      }
    } catch (_) {}
  }

  Future<void> _openActiveTrip(TripModel trip) async {
    // Lấy trạng thái mới nhất từ server trước khi mở lại màn hình chuyến đi
    TripModel latestTrip = trip;
    try {
      latestTrip = await widget.tripRepository.getTripDetails(trip.tripId);
    } catch (_) {}
    if (!mounted) return;

    if (latestTrip.status == TripStatus.completed || latestTrip.status == TripStatus.cancelled) {
      await _loadDashboard();
      return;
    }

    final method = PaymentMethod.fromString(latestTrip.paymentMethod);
    final awaitingPrepayment = latestTrip.status == TripStatus.requested &&
        (method == PaymentMethod.vnpay || method == PaymentMethod.momo) &&
        latestTrip.paymentStatus != 'PAID' &&
        latestTrip.finalAmountVnd > 0;

    if (awaitingPrepayment) {
      final paymentApi = PaymentApi(apiClient: widget.tripRepository.tripApi.apiClient);
      await Navigator.of(context).push(
        MaterialPageRoute(
          builder: (paymentCtx) => PaymentScreen(
            tripId: latestTrip.tripId,
            amountVnd: latestTrip.finalAmountVnd.round(),
            initialMethod: method,
            paymentApi: paymentApi,
            onPaymentSuccess: () {
              if (!paymentCtx.mounted) return;
              Navigator.of(paymentCtx).pushReplacement(
                MaterialPageRoute(
                  builder: (_) => SearchingRadarScreen(
                    trip: latestTrip,
                    tripRepository: widget.tripRepository,
                  ),
                ),
              );
            },
          ),
        ),
      );
      if (!mounted) return;
      await _loadDashboard();
      return;
    }

    final isSearching = latestTrip.status == TripStatus.requested || latestTrip.status == TripStatus.searching;
    await Navigator.of(context).push(
      MaterialPageRoute(
        builder: (_) => isSearching
            ? SearchingRadarScreen(
                trip: latestTrip,
                tripRepository: widget.tripRepository,
              )
            : CustomerActiveTripScreen(
                trip: latestTrip,
                tripRepository: widget.tripRepository,
              ),
      ),
    );
    if (!mounted) return;
    await _loadDashboard();
  }

  Future<void> _handleLogout() async {
    await widget.authRepository.logout();
    if (mounted) {
      Navigator.of(context).pushReplacement(
        MaterialPageRoute(
          builder: (_) => CustomerLoginScreen(
            authRepository: widget.authRepository,
            tripRepository: widget.tripRepository,
          ),
        ),
      );
    }
  }

  @override
  Widget build(BuildContext context) {
    final tabs = [
      _buildHomeTab(),
      WalletScreen(
        walletApi: _walletApi,
        incentiveApi: _incentiveApi,
        refreshTick: _walletRefreshTick,
      ),
      EcoStoreScreen(
        incentiveApi: _incentiveApi,
        refreshTick: _ecoStoreRefreshTick,
      ),
      GreenLeaderboardScreen(
        gamificationApi: _gamificationApi,
        roleFilter: 'CUSTOMER',
        refreshTick: _leaderboardRefreshTick,
      ),
      _buildAccountTab(),
    ];

    return Scaffold(
      backgroundColor: GreenColors.backgroundDark,
      body: IndexedStack(index: _tabIndex, children: tabs),
      bottomNavigationBar: BottomNavigationBar(
        currentIndex: _tabIndex,
        onTap: (i) {
          setState(() {
            _tabIndex = i;
            if (i == 1) _walletRefreshTick++;
            if (i == 2) _ecoStoreRefreshTick++;
            if (i == 3) _leaderboardRefreshTick++;
          });
          if (i == 0 || i == 4) {
            _loadDashboard();
          }
        },
        type: BottomNavigationBarType.fixed,
        backgroundColor: GreenColors.surfaceDark,
        selectedItemColor: GreenColors.primaryEmerald,
        unselectedItemColor: GreenColors.textSecondary,
        items: const [
          BottomNavigationBarItem(icon: Icon(Icons.electric_scooter_rounded), label: 'Đặt xe'),
          BottomNavigationBarItem(icon: Icon(Icons.account_balance_wallet_rounded), label: 'Ví & Carbon'),
          BottomNavigationBarItem(icon: Icon(Icons.card_giftcard_rounded), label: 'Eco-Store'),
          BottomNavigationBarItem(icon: Icon(Icons.emoji_events_rounded), label: 'Xếp hạng'),
          BottomNavigationBarItem(icon: Icon(Icons.person_rounded), label: 'Tài khoản'),
        ],
      ),
    );
  }

  Widget _buildHomeTab() {
    final co2Grams = _carbonSummary?.totalCo2SavedGrams ?? 0.0;
    final pcc = _incentiveSummary?.pccBalance ?? 0.0;
    final pts = _incentiveSummary?.ecoPointsBalance ?? 0;

    return Scaffold(
      backgroundColor: GreenColors.backgroundDark,
      appBar: AppBar(
        backgroundColor: GreenColors.backgroundDark,
        title: const Text('Green Mobility', style: TextStyle(fontWeight: FontWeight.bold)),
        actions: [
          NotificationBellButton(
            unreadCount: _unreadNotifCount,
            onPressed: _openNotificationInbox,
          ),
          IconButton(icon: const Icon(Icons.refresh_rounded), onPressed: _loadDashboard),
        ],
      ),
      body: RefreshIndicator(
        onRefresh: _loadDashboard,
        child: ListView(
          padding: const EdgeInsets.all(20),
          children: [
            if (_activeTrip != null) ...[
              _buildActiveTripBanner(_activeTrip!),
              const SizedBox(height: 16),
            ],
            Container(
              padding: const EdgeInsets.all(20),
              decoration: BoxDecoration(
                gradient: const LinearGradient(colors: [Color(0xFF065F46), Color(0xFF047857)]),
                borderRadius: BorderRadius.circular(20),
              ),
              child: Column(
                crossAxisAlignment: CrossAxisAlignment.start,
                children: [
                  Text(
                    'Chào ${_profile?.fullName ?? 'bạn'}! 🌿',
                    style: const TextStyle(fontSize: 18, fontWeight: FontWeight.bold, color: Colors.white),
                  ),
                  const SizedBox(height: 8),
                  const Text(
                    'Di chuyển thuần điện, giảm phát thải CO2 và nhận Tín chỉ Carbon.',
                    style: TextStyle(fontSize: 13, color: Color(0xFFD1FAE5)),
                  ),
                  const SizedBox(height: 16),
                  ElevatedButton.icon(
                    onPressed: () async {
                      if (_activeTrip != null) {
                        await _openActiveTrip(_activeTrip!);
                        return;
                      }
                      await Navigator.of(context).push(
                        MaterialPageRoute(
                          builder: (_) => RideBookingScreen(
                            tripRepository: widget.tripRepository,
                            authRepository: widget.authRepository,
                            incentiveApi: _incentiveApi,
                          ),
                        ),
                      );
                      if (!mounted) return;
                      await _loadDashboard();
                    },
                    icon: Icon(
                      _activeTrip != null ? Icons.navigation_rounded : Icons.electric_scooter,
                      color: GreenColors.backgroundDark,
                    ),
                    label: Text(
                      _activeTrip != null ? 'Quay lại chuyến đi đang chạy' : 'Đặt xe điện ngay',
                      style: const TextStyle(fontWeight: FontWeight.bold, color: GreenColors.backgroundDark),
                    ),
                    style: ElevatedButton.styleFrom(
                      backgroundColor: GreenColors.primaryEmerald,
                      shape: RoundedRectangleBorder(borderRadius: BorderRadius.circular(12)),
                      padding: const EdgeInsets.symmetric(horizontal: 16, vertical: 12),
                    ),
                  ),
                ],
              ),
            ),
            const SizedBox(height: 20),
            Row(
              children: [
                _statCard('CO2 CẮT GIẢM', GreenFormatters.co2(co2Grams), GreenColors.primaryEmerald),
                const SizedBox(width: 12),
                _statCard('TÍN CHỈ CARBON', GreenFormatters.pcc(pcc), GreenColors.electricCyan),
              ],
            ),
            const SizedBox(height: 12),
            Row(
              children: [
                _statCard('ĐIỂM XANH', GreenFormatters.ecoPoints(pts), GreenColors.accentGold),
                const SizedBox(width: 12),
                _statCard('VOUCHER KHẢ DỤNG', '${_incentiveSummary?.availableVouchersCount ?? 0} mã', Colors.white),
              ],
            ),
            const SizedBox(height: 16),
            InkWell(
              onTap: () {
                Navigator.of(context).push(
                  MaterialPageRoute(
                    builder: (_) => PersonalReportScreen(reportApi: _reportApi),
                  ),
                );
              },
              borderRadius: BorderRadius.circular(16),
              child: Container(
                padding: const EdgeInsets.all(16),
                decoration: BoxDecoration(
                  color: GreenColors.surfaceDark,
                  borderRadius: BorderRadius.circular(16),
                  border: Border.all(color: GreenColors.electricCyan.withValues(alpha: 0.45)),
                ),
                child: const Row(
                  children: [
                    Icon(Icons.bar_chart_rounded, color: GreenColors.electricCyan, size: 28),
                    SizedBox(width: 12),
                    Expanded(
                      child: Column(
                        crossAxisAlignment: CrossAxisAlignment.start,
                        children: [
                          Text(
                            'Báo cáo Tác động Xanh ESG',
                            style: TextStyle(color: Colors.white, fontWeight: FontWeight.bold, fontSize: 14),
                          ),
                          SizedBox(height: 2),
                          Text(
                            'Xem biểu đồ CO2 giảm theo Tuần / Tháng / Năm & quy đổi cây xanh',
                            style: TextStyle(color: GreenColors.textSecondary, fontSize: 11),
                          ),
                        ],
                      ),
                    ),
                    Icon(Icons.chevron_right_rounded, color: GreenColors.electricCyan),
                  ],
                ),
              ),
            ),
          ],
        ),
      ),
    );
  }

  Widget _buildActiveTripBanner(TripModel trip) {
    final statusLabel = TripStatus.getLabel(trip.status);
    final isSearching = trip.status == TripStatus.requested || trip.status == TripStatus.searching;
    final accentColor = trip.status == TripStatus.arrived
        ? GreenColors.electricCyan
        : (trip.status == TripStatus.inTrip ? GreenColors.accentGold : GreenColors.primaryEmerald);

    return InkWell(
      onTap: () => _openActiveTrip(trip),
      borderRadius: BorderRadius.circular(18),
      child: Container(
        padding: const EdgeInsets.all(16),
        decoration: BoxDecoration(
          color: GreenColors.surfaceDark,
          borderRadius: BorderRadius.circular(18),
          border: Border.all(color: accentColor, width: 1.5),
          boxShadow: [
            BoxShadow(
              color: accentColor.withValues(alpha: 0.18),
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
                    color: accentColor.withValues(alpha: 0.16),
                    shape: BoxShape.circle,
                  ),
                  child: Icon(
                    isSearching ? Icons.radar_rounded : Icons.electric_car_rounded,
                    color: accentColor,
                    size: 20,
                  ),
                ),
                const SizedBox(width: 10),
                Expanded(
                  child: Column(
                    crossAxisAlignment: CrossAxisAlignment.start,
                    children: [
                      Text(
                        'CHUYẾN ĐI ĐANG DIỄN RA • #${trip.tripCode}',
                        style: TextStyle(
                          fontSize: 11,
                          fontWeight: FontWeight.bold,
                          color: accentColor,
                          letterSpacing: 0.4,
                        ),
                        maxLines: 1,
                        overflow: TextOverflow.ellipsis,
                      ),
                      const SizedBox(height: 2),
                      Text(
                        statusLabel,
                        style: const TextStyle(
                          fontSize: 15,
                          fontWeight: FontWeight.bold,
                          color: Colors.white,
                        ),
                      ),
                    ],
                  ),
                ),
                Icon(Icons.chevron_right_rounded, color: accentColor, size: 26),
              ],
            ),
            const SizedBox(height: 10),
            Text(
              'Đón: ${trip.pickupAddress}',
              style: const TextStyle(fontSize: 12, color: GreenColors.textSecondary),
              maxLines: 1,
              overflow: TextOverflow.ellipsis,
            ),
            const SizedBox(height: 2),
            Text(
              'Đến: ${trip.dropoffAddress}',
              style: const TextStyle(fontSize: 12, color: GreenColors.textSecondary),
              maxLines: 1,
              overflow: TextOverflow.ellipsis,
            ),
            const SizedBox(height: 12),
            SizedBox(
              width: double.infinity,
              child: ElevatedButton.icon(
                onPressed: () => _openActiveTrip(trip),
                icon: const Icon(Icons.open_in_new_rounded, size: 18, color: GreenColors.backgroundDark),
                label: Text(
                  isSearching ? 'XEM TIẾN TRÌNH TÌM TÀI XẾ' : 'QUAY LẠI THEO DÕI CHUYẾN ĐI',
                  style: const TextStyle(fontWeight: FontWeight.bold, fontSize: 13, color: GreenColors.backgroundDark),
                ),
                style: ElevatedButton.styleFrom(
                  backgroundColor: accentColor,
                  shape: RoundedRectangleBorder(borderRadius: BorderRadius.circular(12)),
                  padding: const EdgeInsets.symmetric(vertical: 11),
                ),
              ),
            ),
          ],
        ),
      ),
    );
  }

  Widget _statCard(String label, String val, Color valueColor) {
    return Expanded(
      child: Container(
        padding: const EdgeInsets.all(16),
        decoration: BoxDecoration(
          color: GreenColors.surfaceDark,
          borderRadius: BorderRadius.circular(16),
          border: Border.all(color: GreenColors.cardBorder),
        ),
        child: Column(
          crossAxisAlignment: CrossAxisAlignment.start,
          children: [
            Text(label, style: const TextStyle(fontSize: 10, color: GreenColors.textSecondary, fontWeight: FontWeight.w600)),
            const SizedBox(height: 6),
            Text(val, style: TextStyle(fontSize: 16, fontWeight: FontWeight.bold, color: valueColor)),
          ],
        ),
      ),
    );
  }

  Widget _buildAccountTab() {
    return Scaffold(
      backgroundColor: GreenColors.backgroundDark,
      appBar: AppBar(backgroundColor: GreenColors.backgroundDark, title: const Text('Tài khoản')),
      body: ListView(
        padding: const EdgeInsets.all(20),
        children: [
          Container(
            padding: const EdgeInsets.all(20),
            decoration: BoxDecoration(
              color: GreenColors.surfaceDark,
              borderRadius: BorderRadius.circular(18),
              border: Border.all(color: GreenColors.cardBorder),
            ),
            child: Column(
              crossAxisAlignment: CrossAxisAlignment.start,
              children: [
                Text(_profile?.fullName ?? 'Khách hàng Green Mobility',
                    style: const TextStyle(fontSize: 18, fontWeight: FontWeight.bold, color: Colors.white)),
                const SizedBox(height: 4),
                Text(_profile?.phoneNumber ?? '', style: const TextStyle(color: GreenColors.textSecondary)),
                const SizedBox(height: 12),
                Text('Tổng số chuyến xanh: ${_carbonSummary?.totalTrips ?? 0}',
                    style: const TextStyle(color: GreenColors.primaryEmerald, fontWeight: FontWeight.w600)),
              ],
            ),
          ),
          const SizedBox(height: 16),
          InkWell(
            onTap: () {
              Navigator.of(context).push(
                MaterialPageRoute(
                  builder: (_) => CustomerTripHistoryScreen(
                    tripApi: widget.tripRepository.tripApi,
                    disputeApi: DisputeApi(apiClient: widget.tripRepository.tripApi.apiClient),
                    carbonApi: _carbonApi,
                  ),
                ),
              );
            },
            borderRadius: BorderRadius.circular(16),
            child: Container(
              padding: const EdgeInsets.all(16),
              decoration: BoxDecoration(
                color: GreenColors.surfaceDark,
                borderRadius: BorderRadius.circular(16),
                border: Border.all(color: GreenColors.cardBorder),
              ),
              child: const Row(
                children: [
                  Icon(Icons.history_rounded, color: GreenColors.electricCyan, size: 24),
                  SizedBox(width: 12),
                  Expanded(
                    child: Column(
                      crossAxisAlignment: CrossAxisAlignment.start,
                      children: [
                        Text(
                          'Lịch sử chuyến đi',
                          style: TextStyle(color: Colors.white, fontWeight: FontWeight.bold, fontSize: 14),
                        ),
                        SizedBox(height: 2),
                        Text(
                          'Xem lại hành trình, Chứng nhận Xanh & gửi khiếu nại',
                          style: TextStyle(color: GreenColors.textSecondary, fontSize: 11),
                        ),
                      ],
                    ),
                  ),
                  Icon(Icons.chevron_right_rounded, color: Colors.white54),
                ],
              ),
            ),
          ),
          const SizedBox(height: 12),
          InkWell(
            onTap: () {
              Navigator.of(context).push(
                MaterialPageRoute(
                  builder: (_) => MyDisputesScreen(
                    disputeApi: DisputeApi(apiClient: widget.tripRepository.tripApi.apiClient),
                  ),
                ),
              );
            },
            borderRadius: BorderRadius.circular(16),
            child: Container(
              padding: const EdgeInsets.all(16),
              decoration: BoxDecoration(
                color: GreenColors.surfaceDark,
                borderRadius: BorderRadius.circular(16),
                border: Border.all(color: GreenColors.cardBorder),
              ),
              child: const Row(
                children: [
                  Icon(Icons.gavel_rounded, color: GreenColors.accentGold, size: 24),
                  SizedBox(width: 12),
                  Expanded(
                    child: Column(
                      crossAxisAlignment: CrossAxisAlignment.start,
                      children: [
                        Text(
                          'Khiếu nại của tôi',
                          style: TextStyle(color: Colors.white, fontWeight: FontWeight.bold, fontSize: 14),
                        ),
                        SizedBox(height: 2),
                        Text(
                          'Theo dõi trạng thái xử lý, hoàn tiền & đền bù EcoPoints',
                          style: TextStyle(color: GreenColors.textSecondary, fontSize: 11),
                        ),
                      ],
                    ),
                  ),
                  Icon(Icons.chevron_right_rounded, color: Colors.white54),
                ],
              ),
            ),
          ),
          const SizedBox(height: 20),
          ElevatedButton.icon(
            onPressed: _handleLogout,
            icon: const Icon(Icons.logout_rounded),
            label: const Text('Đăng xuất'),
            style: ElevatedButton.styleFrom(
              backgroundColor: GreenColors.errorRed,
              foregroundColor: Colors.white,
              padding: const EdgeInsets.symmetric(vertical: 14),
              shape: RoundedRectangleBorder(borderRadius: BorderRadius.circular(14)),
            ),
          ),
        ],
      ),
    );
  }
}
