import 'dart:math' as math;
import 'package:core_model/core_model.dart';
import 'package:core_network/core_network.dart';
import 'package:core_ui/core_ui.dart';
import 'package:flutter/material.dart';

class DriverGreenHubScreen extends StatefulWidget {
  final GamificationApi gamificationApi;
  final ReportApi reportApi;

  const DriverGreenHubScreen({
    super.key,
    required this.gamificationApi,
    required this.reportApi,
  });

  @override
  State<DriverGreenHubScreen> createState() => _DriverGreenHubScreenState();
}

class _DriverGreenHubScreenState extends State<DriverGreenHubScreen>
    with SingleTickerProviderStateMixin {
  late final TabController _tabController;
  String _reportPeriod = 'WEEKLY';
  String _lbPeriod = 'WEEKLY';
  bool _isLoading = true;

  PersonalEsgReportModel? _report;
  LeaderboardResponseModel? _leaderboard;
  GamificationProfileModel? _profile;
  List<EcoBadgeModel> _badges = [];

  @override
  void initState() {
    super.initState();
    _tabController = TabController(length: 3, vsync: this);
    _loadAll();
  }

  @override
  void dispose() {
    _tabController.dispose();
    super.dispose();
  }

  Future<void> _loadAll() async {
    setState(() => _isLoading = true);
    try {
      final results = await Future.wait([
        widget.reportApi.getPersonalReport(period: _reportPeriod),
        widget.gamificationApi.getLeaderboard(
          period: _lbPeriod,
          role: 'DRIVER',
          limit: 20,
        ),
        widget.gamificationApi.getProfile(),
        widget.gamificationApi.getBadges(),
      ]);
      if (mounted) {
        setState(() {
          _report = results[0] as PersonalEsgReportModel;
          _leaderboard = results[1] as LeaderboardResponseModel;
          _profile = results[2] as GamificationProfileModel;
          _badges = results[3] as List<EcoBadgeModel>;
          _isLoading = false;
        });
      }
    } catch (_) {
      if (mounted) setState(() => _isLoading = false);
    }
  }

  @override
  Widget build(BuildContext context) {
    return Scaffold(
      backgroundColor: GreenColors.backgroundDark,
      appBar: AppBar(
        backgroundColor: GreenColors.backgroundDark,
        title: const Text(
          'Báo cáo Xanh & Xếp hạng Tài xế',
          style: TextStyle(fontWeight: FontWeight.bold, fontSize: 16),
        ),
        actions: [
          IconButton(onPressed: _loadAll, icon: const Icon(Icons.refresh_rounded)),
        ],
        bottom: TabBar(
          controller: _tabController,
          indicatorColor: GreenColors.primaryEmerald,
          labelColor: GreenColors.primaryEmerald,
          unselectedLabelColor: GreenColors.textSecondary,
          tabs: const [
            Tab(text: 'Báo cáo ESG'),
            Tab(text: 'Top Tài xế'),
            Tab(text: 'Huy hiệu'),
          ],
        ),
      ),
      body: _isLoading
          ? const Center(child: CircularProgressIndicator(color: GreenColors.primaryEmerald))
          : TabBarView(
              controller: _tabController,
              children: [
                _buildReportTab(),
                _buildLeaderboardTab(),
                _buildBadgesTab(),
              ],
            ),
    );
  }

  Widget _buildReportTab() {
    final r = _report;
    final pts = r?.timeSeries ?? [];
    final displayPts = pts.length > 10 ? pts.sublist(pts.length - 10) : pts;
    final maxCo2 = displayPts.fold<double>(1.0, (p, e) => math.max(p, e.co2SavedGrams));

    return RefreshIndicator(
      onRefresh: _loadAll,
      child: ListView(
        padding: const EdgeInsets.all(16),
        children: [
          Row(
            children: ['WEEKLY', 'MONTHLY', 'YEARLY'].map((p) {
              final active = _reportPeriod == p;
              final label = p == 'WEEKLY' ? '7 ngày' : (p == 'MONTHLY' ? 'Tháng này' : 'Năm nay');
              return Expanded(
                child: Padding(
                  padding: const EdgeInsets.symmetric(horizontal: 3),
                  child: GestureDetector(
                    onTap: () {
                      setState(() => _reportPeriod = p);
                      _loadAll();
                    },
                    child: Container(
                      padding: const EdgeInsets.symmetric(vertical: 10),
                      decoration: BoxDecoration(
                        color: active ? GreenColors.primaryEmerald.withValues(alpha: 0.2) : GreenColors.surfaceDark,
                        borderRadius: BorderRadius.circular(12),
                        border: Border.all(color: active ? GreenColors.primaryEmerald : GreenColors.cardBorder),
                      ),
                      alignment: Alignment.center,
                      child: Text(
                        label,
                        style: TextStyle(
                          color: active ? GreenColors.primaryEmerald : GreenColors.textSecondary,
                          fontWeight: FontWeight.bold,
                          fontSize: 12,
                        ),
                      ),
                    ),
                  ),
                ),
              );
            }).toList(),
          ),
          const SizedBox(height: 16),
          Container(
            padding: const EdgeInsets.all(18),
            decoration: BoxDecoration(
              gradient: const LinearGradient(colors: [Color(0xFF065F46), Color(0xFF047857)]),
              borderRadius: BorderRadius.circular(18),
            ),
            child: Column(
              crossAxisAlignment: CrossAxisAlignment.start,
              children: [
                Text(
                  'ĐÓNG GÓP GIẢM PHÁT THẢI • ${r?.periodLabel.toUpperCase() ?? ''}',
                  style: const TextStyle(color: Color(0xFFA7F3D0), fontSize: 10, fontWeight: FontWeight.bold),
                ),
                const SizedBox(height: 8),
                Text(
                  GreenFormatters.co2(r?.totalCo2SavedGrams ?? 0),
                  style: const TextStyle(color: Colors.white, fontSize: 28, fontWeight: FontWeight.w900),
                ),
                const SizedBox(height: 6),
                Text(
                  '${r?.totalTrips ?? 0} chuyến hoàn thành • ${(r?.totalDistanceKm ?? 0).toStringAsFixed(1)} km • ${GreenFormatters.pcc(r?.totalPccEarned ?? 0)}',
                  style: const TextStyle(color: Color(0xFFD1FAE5), fontSize: 12),
                ),
              ],
            ),
          ),
          const SizedBox(height: 14),
          Container(
            padding: const EdgeInsets.all(16),
            decoration: BoxDecoration(
              color: GreenColors.surfaceDark,
              borderRadius: BorderRadius.circular(16),
              border: Border.all(color: GreenColors.cardBorder),
            ),
            child: Column(
              crossAxisAlignment: CrossAxisAlignment.start,
              children: [
                const Text('Biểu đồ CO2 đóng góp', style: TextStyle(color: Colors.white, fontWeight: FontWeight.bold)),
                const SizedBox(height: 14),
                SizedBox(
                  height: 130,
                  child: Row(
                    crossAxisAlignment: CrossAxisAlignment.end,
                    children: displayPts.map((pt) {
                      final h = math.max(6.0, (pt.co2SavedGrams / maxCo2).clamp(0.0, 1.0) * 95.0);
                      return Expanded(
                        child: Padding(
                          padding: const EdgeInsets.symmetric(horizontal: 2),
                          child: Column(
                            mainAxisAlignment: MainAxisAlignment.end,
                            children: [
                              Container(
                                height: h,
                                decoration: BoxDecoration(
                                  color: pt.co2SavedGrams > 0 ? GreenColors.primaryEmerald : GreenColors.cardBorder,
                                  borderRadius: BorderRadius.circular(4),
                                ),
                              ),
                              const SizedBox(height: 5),
                              Text(pt.label, style: const TextStyle(color: GreenColors.textSecondary, fontSize: 9)),
                            ],
                          ),
                        ),
                      );
                    }).toList(),
                  ),
                ),
              ],
            ),
          ),
        ],
      ),
    );
  }

  Widget _buildLeaderboardTab() {
    final entries = _leaderboard?.entries ?? [];
    final myEntry = _leaderboard?.currentUserEntry;
    return RefreshIndicator(
      onRefresh: _loadAll,
      child: ListView(
        padding: const EdgeInsets.all(16),
        children: [
          Row(
            children: ['WEEKLY', 'MONTHLY', 'ALL_TIME'].map((p) {
              final active = _lbPeriod == p;
              final label = p == 'WEEKLY' ? 'Tuần này' : (p == 'MONTHLY' ? 'Tháng này' : 'Tất cả');
              return Expanded(
                child: Padding(
                  padding: const EdgeInsets.symmetric(horizontal: 3),
                  child: GestureDetector(
                    onTap: () {
                      setState(() => _lbPeriod = p);
                      _loadAll();
                    },
                    child: Container(
                      padding: const EdgeInsets.symmetric(vertical: 10),
                      decoration: BoxDecoration(
                        color: active ? GreenColors.primaryEmerald.withValues(alpha: 0.2) : GreenColors.surfaceDark,
                        borderRadius: BorderRadius.circular(12),
                        border: Border.all(color: active ? GreenColors.primaryEmerald : GreenColors.cardBorder),
                      ),
                      alignment: Alignment.center,
                      child: Text(
                        label,
                        style: TextStyle(
                          color: active ? GreenColors.primaryEmerald : GreenColors.textSecondary,
                          fontWeight: FontWeight.bold,
                          fontSize: 12,
                        ),
                      ),
                    ),
                  ),
                ),
              );
            }).toList(),
          ),
          const SizedBox(height: 14),
          if (myEntry != null)
            Container(
              margin: const EdgeInsets.only(bottom: 14),
              padding: const EdgeInsets.all(14),
              decoration: BoxDecoration(
                color: GreenColors.primaryEmerald.withValues(alpha: 0.14),
                borderRadius: BorderRadius.circular(14),
                border: Border.all(color: GreenColors.primaryEmerald),
              ),
              child: Row(
                mainAxisAlignment: MainAxisAlignment.spaceBetween,
                children: [
                  Text('Hạng của bạn: #${myEntry.rank}',
                      style: const TextStyle(color: Colors.white, fontWeight: FontWeight.bold)),
                  Text(GreenFormatters.co2(myEntry.co2SavedGrams),
                      style: const TextStyle(color: GreenColors.primaryEmerald, fontWeight: FontWeight.bold)),
                ],
              ),
            ),
          ...entries.map((e) => Container(
                margin: const EdgeInsets.only(bottom: 10),
                padding: const EdgeInsets.all(14),
                decoration: BoxDecoration(
                  color: e.isCurrentUser ? GreenColors.primaryEmerald.withValues(alpha: 0.12) : GreenColors.surfaceDark,
                  borderRadius: BorderRadius.circular(14),
                  border: Border.all(color: e.isCurrentUser ? GreenColors.primaryEmerald : GreenColors.cardBorder),
                ),
                child: Row(
                  children: [
                    SizedBox(
                      width: 34,
                      child: Text('#${e.rank}',
                          style: TextStyle(
                              color: e.rank <= 3 ? GreenColors.accentGold : GreenColors.textSecondary,
                              fontWeight: FontWeight.bold)),
                    ),
                    Expanded(
                      child: Column(
                        crossAxisAlignment: CrossAxisAlignment.start,
                        children: [
                          Text(e.fullName, style: const TextStyle(color: Colors.white, fontWeight: FontWeight.w600)),
                          Text('${e.totalTrips} chuyến xanh',
                              style: const TextStyle(color: GreenColors.textSecondary, fontSize: 11)),
                        ],
                      ),
                    ),
                    Text(GreenFormatters.co2(e.co2SavedGrams),
                        style: const TextStyle(color: GreenColors.primaryEmerald, fontWeight: FontWeight.bold)),
                  ],
                ),
              )),
        ],
      ),
    );
  }

  Widget _buildBadgesTab() {
    final p = _profile;
    return RefreshIndicator(
      onRefresh: _loadAll,
      child: ListView(
        padding: const EdgeInsets.all(16),
        children: [
          Container(
            padding: const EdgeInsets.all(16),
            decoration: BoxDecoration(
              color: GreenColors.surfaceDark,
              borderRadius: BorderRadius.circular(16),
              border: Border.all(color: GreenColors.primaryEmerald.withValues(alpha: 0.4)),
            ),
            child: Row(
              mainAxisAlignment: MainAxisAlignment.spaceBetween,
              children: [
                Column(
                  crossAxisAlignment: CrossAxisAlignment.start,
                  children: [
                    Text(p?.greenTierLabel ?? 'Tài xế Xanh',
                        style: const TextStyle(color: Colors.white, fontWeight: FontWeight.bold, fontSize: 16)),
                    const SizedBox(height: 4),
                    Text(
                      'Huy hiệu: ${p?.unlockedBadgesCount ?? 0}/${p?.totalBadgesCount ?? _badges.length} • Chuỗi: ${p?.streak.currentStreakDays ?? 0} ngày 🔥',
                      style: const TextStyle(color: GreenColors.textSecondary, fontSize: 12),
                    ),
                  ],
                ),
              ],
            ),
          ),
          const SizedBox(height: 14),
          ..._badges.map((b) => Container(
                margin: const EdgeInsets.only(bottom: 10),
                padding: const EdgeInsets.all(14),
                decoration: BoxDecoration(
                  color: b.unlocked ? GreenColors.primaryEmerald.withValues(alpha: 0.1) : GreenColors.surfaceDark,
                  borderRadius: BorderRadius.circular(14),
                  border: Border.all(color: b.unlocked ? GreenColors.primaryEmerald : GreenColors.cardBorder),
                ),
                child: Column(
                  crossAxisAlignment: CrossAxisAlignment.start,
                  children: [
                    Row(
                      mainAxisAlignment: MainAxisAlignment.spaceBetween,
                      children: [
                        Text(b.name, style: const TextStyle(color: Colors.white, fontWeight: FontWeight.bold)),
                        Text(
                          b.unlocked ? 'Đã đạt ✓' : '${b.progressPercent.toStringAsFixed(0)}%',
                          style: TextStyle(
                            color: b.unlocked ? GreenColors.primaryEmerald : GreenColors.textSecondary,
                            fontSize: 12,
                            fontWeight: FontWeight.bold,
                          ),
                        ),
                      ],
                    ),
                    const SizedBox(height: 4),
                    Text(b.description, style: const TextStyle(color: GreenColors.textSecondary, fontSize: 12)),
                    const SizedBox(height: 8),
                    LinearProgressIndicator(
                      value: (b.progressPercent / 100.0).clamp(0.0, 1.0),
                      minHeight: 5,
                      backgroundColor: GreenColors.backgroundDark,
                      valueColor: const AlwaysStoppedAnimation<Color>(GreenColors.primaryEmerald),
                    ),
                  ],
                ),
              )),
        ],
      ),
    );
  }
}
