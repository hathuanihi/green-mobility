import 'package:core_model/core_model.dart';
import 'package:core_network/core_network.dart';
import 'package:core_ui/core_ui.dart';
import 'package:flutter/material.dart';

class GreenLeaderboardScreen extends StatefulWidget {
  final GamificationApi gamificationApi;
  final String roleFilter;
  final int refreshTick;

  const GreenLeaderboardScreen({
    super.key,
    required this.gamificationApi,
    this.roleFilter = 'CUSTOMER',
    this.refreshTick = 0,
  });

  @override
  State<GreenLeaderboardScreen> createState() => _GreenLeaderboardScreenState();
}

class _GreenLeaderboardScreenState extends State<GreenLeaderboardScreen>
    with SingleTickerProviderStateMixin {
  late final TabController _tabController;
  String _period = 'WEEKLY';
  bool _isLoading = true;
  bool _isSyncing = false;

  LeaderboardResponseModel? _leaderboard;
  GamificationProfileModel? _profile;
  List<EcoBadgeModel> _badges = [];

  @override
  void initState() {
    super.initState();
    _tabController = TabController(length: 2, vsync: this);
    _loadData();
  }

  @override
  void didUpdateWidget(covariant GreenLeaderboardScreen oldWidget) {
    super.didUpdateWidget(oldWidget);
    if (oldWidget.refreshTick != widget.refreshTick) {
      _loadData();
    }
  }

  @override
  void dispose() {
    _tabController.dispose();
    super.dispose();
  }

  Future<void> _loadData() async {
    setState(() => _isLoading = true);
    try {
      final results = await Future.wait([
        widget.gamificationApi.getLeaderboard(
          period: _period,
          role: widget.roleFilter,
          limit: 20,
        ),
        widget.gamificationApi.getProfile(),
        widget.gamificationApi.getBadges(),
      ]);
      if (mounted) {
        setState(() {
          _leaderboard = results[0] as LeaderboardResponseModel;
          _profile = results[1] as GamificationProfileModel;
          _badges = results[2] as List<EcoBadgeModel>;
          _isLoading = false;
        });
      }
    } catch (_) {
      if (mounted) setState(() => _isLoading = false);
    }
  }

  Future<void> _syncBadges() async {
    setState(() => _isSyncing = true);
    try {
      await widget.gamificationApi.syncProfile();
      await _loadData();
      if (mounted) {
        ScaffoldMessenger.of(context).showSnackBar(
          const SnackBar(
            content: Text('Đã đồng bộ chuỗi ngày xanh và huy hiệu thành tựu!'),
            backgroundColor: GreenColors.primaryDark,
          ),
        );
      }
    } catch (_) {}
    if (mounted) setState(() => _isSyncing = false);
  }

  @override
  Widget build(BuildContext context) {
    return Scaffold(
      backgroundColor: GreenColors.backgroundDark,
      appBar: AppBar(
        backgroundColor: GreenColors.backgroundDark,
        title: const Text(
          'Sống Xanh & Thành tựu',
          style: TextStyle(fontWeight: FontWeight.bold),
        ),
        actions: [
          IconButton(
            onPressed: _isSyncing ? null : _syncBadges,
            tooltip: 'Đồng bộ huy hiệu',
            icon: _isSyncing
                ? const SizedBox(
                    width: 18,
                    height: 18,
                    child: CircularProgressIndicator(
                      strokeWidth: 2,
                      color: GreenColors.primaryEmerald,
                    ),
                  )
                : const Icon(Icons.sync_rounded),
          ),
        ],
        bottom: TabBar(
          controller: _tabController,
          indicatorColor: GreenColors.primaryEmerald,
          labelColor: GreenColors.primaryEmerald,
          unselectedLabelColor: GreenColors.textSecondary,
          tabs: const [
            Tab(icon: Icon(Icons.leaderboard_rounded, size: 18), text: 'Bảng xếp hạng'),
            Tab(icon: Icon(Icons.workspace_premium_rounded, size: 18), text: 'Huy hiệu & Chuỗi'),
          ],
        ),
      ),
      body: _isLoading
          ? const Center(child: CircularProgressIndicator(color: GreenColors.primaryEmerald))
          : TabBarView(
              controller: _tabController,
              children: [
                _buildLeaderboardTab(),
                _buildBadgesTab(),
              ],
            ),
    );
  }

  Widget _buildLeaderboardTab() {
    final entries = _leaderboard?.entries ?? [];
    final myEntry = _leaderboard?.currentUserEntry;
    final top3 = entries.take(3).toList();

    return RefreshIndicator(
      onRefresh: _loadData,
      child: ListView(
        padding: const EdgeInsets.all(16),
        children: [
          // Period Chips
          Row(
            children: [
              _periodChip('WEEKLY', 'Tuần này'),
              const SizedBox(width: 8),
              _periodChip('MONTHLY', 'Tháng này'),
              const SizedBox(width: 8),
              _periodChip('ALL_TIME', 'Tất cả'),
            ],
          ),
          const SizedBox(height: 16),

          // My Rank Highlight Card
          if (myEntry != null)
            Container(
              padding: const EdgeInsets.all(16),
              margin: const EdgeInsets.only(bottom: 16),
              decoration: BoxDecoration(
                gradient: const LinearGradient(
                  colors: [Color(0xFF064E3B), Color(0xFF0F766E)],
                ),
                borderRadius: BorderRadius.circular(18),
                border: Border.all(
                  color: GreenColors.primaryEmerald.withValues(alpha: 0.5),
                ),
              ),
              child: Row(
                children: [
                  Container(
                    width: 46,
                    height: 46,
                    decoration: BoxDecoration(
                      color: Colors.black26,
                      borderRadius: BorderRadius.circular(14),
                    ),
                    alignment: Alignment.center,
                    child: Text(
                      '#${myEntry.rank}',
                      style: const TextStyle(
                        color: GreenColors.accentGold,
                        fontWeight: FontWeight.w900,
                        fontSize: 16,
                      ),
                    ),
                  ),
                  const SizedBox(width: 12),
                  Expanded(
                    child: Column(
                      crossAxisAlignment: CrossAxisAlignment.start,
                      children: [
                        const Text(
                          'THỨ HẠNG CỦA BẠN',
                          style: TextStyle(
                            color: Color(0xFFA7F3D0),
                            fontSize: 10,
                            fontWeight: FontWeight.w700,
                            letterSpacing: 0.6,
                          ),
                        ),
                        const SizedBox(height: 2),
                        Text(
                          '${GreenFormatters.co2(myEntry.co2SavedGrams)} • ${myEntry.totalTrips} chuyến',
                          style: const TextStyle(
                            color: Colors.white,
                            fontWeight: FontWeight.bold,
                            fontSize: 14,
                          ),
                        ),
                        if ((_leaderboard?.nextRankGapGrams ?? 0) > 0)
                          Text(
                            'Cần thêm ${GreenFormatters.co2(_leaderboard!.nextRankGapGrams)} để lên hạng #${myEntry.rank - 1}',
                            style: const TextStyle(
                              color: Color(0xFFD1FAE5),
                              fontSize: 11,
                            ),
                          ),
                      ],
                    ),
                  ),
                ],
              ),
            ),

          // Top 3 Podium
          if (top3.isNotEmpty) ...[
            _buildPodium(top3),
            const SizedBox(height: 18),
          ],

          // Full Leaderboard List
          Row(
            mainAxisAlignment: MainAxisAlignment.spaceBetween,
            children: [
              const Text(
                'Top Chiến binh Sống xanh',
                style: TextStyle(
                  color: Colors.white,
                  fontWeight: FontWeight.bold,
                  fontSize: 15,
                ),
              ),
              Text(
                '${_leaderboard?.totalParticipants ?? 0} thành viên',
                style: const TextStyle(
                  color: GreenColors.textSecondary,
                  fontSize: 12,
                ),
              ),
            ],
          ),
          const SizedBox(height: 10),
          if (entries.isEmpty)
            Container(
              padding: const EdgeInsets.all(28),
              decoration: BoxDecoration(
                color: GreenColors.surfaceDark,
                borderRadius: BorderRadius.circular(16),
                border: Border.all(color: GreenColors.cardBorder),
              ),
              child: const Column(
                children: [
                  Icon(Icons.eco_outlined, color: GreenColors.primaryEmerald, size: 36),
                  SizedBox(height: 8),
                  Text(
                    'Chưa có dữ liệu xếp hạng trong kỳ này',
                    style: TextStyle(color: GreenColors.textSecondary, fontSize: 13),
                  ),
                ],
              ),
            )
          else
            ...entries.map((entry) => _buildLeaderboardRow(entry)),
        ],
      ),
    );
  }

  Widget _periodChip(String key, String label) {
    final active = _period == key;
    return Expanded(
      child: GestureDetector(
        onTap: () {
          if (_period != key) {
            setState(() => _period = key);
            _loadData();
          }
        },
        child: Container(
          padding: const EdgeInsets.symmetric(vertical: 10),
          decoration: BoxDecoration(
            color: active
                ? GreenColors.primaryEmerald.withValues(alpha: 0.2)
                : GreenColors.surfaceDark,
            borderRadius: BorderRadius.circular(12),
            border: Border.all(
              color: active ? GreenColors.primaryEmerald : GreenColors.cardBorder,
            ),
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
    );
  }

  Widget _buildPodium(List<LeaderboardEntryModel> top3) {
    return Container(
      padding: const EdgeInsets.symmetric(vertical: 18, horizontal: 12),
      decoration: BoxDecoration(
        color: GreenColors.surfaceDark,
        borderRadius: BorderRadius.circular(20),
        border: Border.all(color: GreenColors.cardBorder),
      ),
      child: Row(
        crossAxisAlignment: CrossAxisAlignment.end,
        children: [
          Expanded(
            child: top3.length > 1
                ? _podiumColumn(top3[1], const Color(0xFFCBD5E1), 76)
                : const SizedBox(),
          ),
          Expanded(
            child: _podiumColumn(top3[0], GreenColors.accentGold, 98),
          ),
          Expanded(
            child: top3.length > 2
                ? _podiumColumn(top3[2], const Color(0xFFFB923C), 64)
                : const SizedBox(),
          ),
        ],
      ),
    );
  }

  Widget _podiumColumn(LeaderboardEntryModel entry, Color color, double barHeight) {
    final initials = entry.fullName.trim().isNotEmpty
        ? entry.fullName.trim().split(' ').last.substring(0, 1).toUpperCase()
        : 'G';
    return Column(
      mainAxisSize: MainAxisSize.min,
      children: [
        CircleAvatar(
          radius: entry.rank == 1 ? 24 : 20,
          backgroundColor: color.withValues(alpha: 0.2),
          child: Text(
            initials,
            style: TextStyle(color: color, fontWeight: FontWeight.w900, fontSize: 16),
          ),
        ),
        const SizedBox(height: 6),
        Text(
          entry.fullName,
          maxLines: 1,
          overflow: TextOverflow.ellipsis,
          style: const TextStyle(color: Colors.white, fontSize: 11, fontWeight: FontWeight.w600),
        ),
        const SizedBox(height: 2),
        Text(
          GreenFormatters.co2(entry.co2SavedGrams),
          style: TextStyle(color: color, fontSize: 11, fontWeight: FontWeight.bold),
        ),
        const SizedBox(height: 8),
        Container(
          height: barHeight,
          margin: const EdgeInsets.symmetric(horizontal: 6),
          decoration: BoxDecoration(
            color: color.withValues(alpha: 0.16),
            borderRadius: const BorderRadius.vertical(top: Radius.circular(12)),
            border: Border.all(color: color.withValues(alpha: 0.45)),
          ),
          alignment: Alignment.center,
          child: Text(
            '#${entry.rank}',
            style: TextStyle(color: color, fontWeight: FontWeight.w900, fontSize: 20),
          ),
        ),
      ],
    );
  }

  Widget _buildLeaderboardRow(LeaderboardEntryModel entry) {
    final highlight = entry.isCurrentUser;
    return Container(
      margin: const EdgeInsets.only(bottom: 10),
      padding: const EdgeInsets.symmetric(horizontal: 14, vertical: 12),
      decoration: BoxDecoration(
        color: highlight
            ? GreenColors.primaryEmerald.withValues(alpha: 0.14)
            : GreenColors.surfaceDark,
        borderRadius: BorderRadius.circular(14),
        border: Border.all(
          color: highlight ? GreenColors.primaryEmerald : GreenColors.cardBorder,
        ),
      ),
      child: Row(
        children: [
          SizedBox(
            width: 34,
            child: Text(
              '#${entry.rank}',
              style: TextStyle(
                color: entry.rank <= 3 ? GreenColors.accentGold : GreenColors.textSecondary,
                fontWeight: FontWeight.w800,
                fontSize: 13,
              ),
            ),
          ),
          Expanded(
            child: Column(
              crossAxisAlignment: CrossAxisAlignment.start,
              children: [
                Text(
                  highlight ? '${entry.fullName} (Bạn)' : entry.fullName,
                  style: const TextStyle(
                    color: Colors.white,
                    fontWeight: FontWeight.w600,
                    fontSize: 13,
                  ),
                  maxLines: 1,
                  overflow: TextOverflow.ellipsis,
                ),
                const SizedBox(height: 2),
                Text(
                  '${entry.totalTrips} chuyến xanh',
                  style: const TextStyle(color: GreenColors.textSecondary, fontSize: 11),
                ),
              ],
            ),
          ),
          Text(
            GreenFormatters.co2(entry.co2SavedGrams),
            style: const TextStyle(
              color: GreenColors.primaryEmerald,
              fontWeight: FontWeight.bold,
              fontSize: 13,
            ),
          ),
        ],
      ),
    );
  }

  Widget _buildBadgesTab() {
    final p = _profile;
    return RefreshIndicator(
      onRefresh: _loadData,
      child: ListView(
        padding: const EdgeInsets.all(16),
        children: [
          // Green Tier & Streak Hero Card
          Container(
            padding: const EdgeInsets.all(18),
            decoration: BoxDecoration(
              gradient: const LinearGradient(
                colors: [Color(0xFF065F46), Color(0xFF155E75)],
              ),
              borderRadius: BorderRadius.circular(20),
            ),
            child: Column(
              crossAxisAlignment: CrossAxisAlignment.start,
              children: [
                Row(
                  mainAxisAlignment: MainAxisAlignment.spaceBetween,
                  children: [
                    Column(
                      crossAxisAlignment: CrossAxisAlignment.start,
                      children: [
                        const Text(
                          'DANH HIỆU HIỆN TẠI',
                          style: TextStyle(color: Color(0xFFA7F3D0), fontSize: 10, fontWeight: FontWeight.bold),
                        ),
                        const SizedBox(height: 4),
                        Text(
                          p?.greenTierLabel ?? 'Mầm Xanh Khởi đầu',
                          style: const TextStyle(color: Colors.white, fontSize: 18, fontWeight: FontWeight.w900),
                        ),
                      ],
                    ),
                    Container(
                      padding: const EdgeInsets.symmetric(horizontal: 12, vertical: 8),
                      decoration: BoxDecoration(
                        color: Colors.black26,
                        borderRadius: BorderRadius.circular(14),
                      ),
                      child: Row(
                        children: [
                          const Icon(Icons.local_fire_department_rounded, color: GreenColors.accentGold, size: 20),
                          const SizedBox(width: 4),
                          Text(
                            '${p?.streak.currentStreakDays ?? 0} ngày',
                            style: const TextStyle(color: Colors.white, fontWeight: FontWeight.bold, fontSize: 13),
                          ),
                        ],
                      ),
                    ),
                  ],
                ),
                const SizedBox(height: 14),
                ClipRRect(
                  borderRadius: BorderRadius.circular(8),
                  child: LinearProgressIndicator(
                    value: ((p?.tierProgressPercent ?? 0) / 100.0).clamp(0.0, 1.0),
                    minHeight: 8,
                    backgroundColor: Colors.black26,
                    valueColor: const AlwaysStoppedAnimation<Color>(GreenColors.primaryEmerald),
                  ),
                ),
                const SizedBox(height: 8),
                Row(
                  mainAxisAlignment: MainAxisAlignment.spaceBetween,
                  children: [
                    Text(
                      'Tích lũy: ${GreenFormatters.co2(p?.lifetimeCo2SavedGrams ?? 0)}',
                      style: const TextStyle(color: Color(0xFFD1FAE5), fontSize: 11),
                    ),
                    Text(
                      'Mốc tiếp: ${GreenFormatters.co2(p?.nextTierCo2Grams ?? 1000)}',
                      style: const TextStyle(color: Color(0xFFD1FAE5), fontSize: 11),
                    ),
                  ],
                ),
              ],
            ),
          ),
          const SizedBox(height: 14),

          // Streak Summary Row
          Row(
            children: [
              _miniMetric('Chuỗi kỷ lục', '${p?.streak.longestStreakDays ?? 0} ngày', GreenColors.accentGold),
              const SizedBox(width: 10),
              _miniMetric('Huy hiệu đạt', '${p?.unlockedBadgesCount ?? 0}/${p?.totalBadgesCount ?? _badges.length}', GreenColors.primaryEmerald),
              const SizedBox(width: 10),
              _miniMetric('Quãng đường', '${(p?.totalDistanceKm ?? 0).toStringAsFixed(1)} km', GreenColors.electricCyan),
            ],
          ),
          const SizedBox(height: 18),

          const Text(
            'Bộ sưu tập Huy hiệu Sống xanh',
            style: TextStyle(color: Colors.white, fontWeight: FontWeight.bold, fontSize: 15),
          ),
          const SizedBox(height: 12),

          GridView.builder(
            shrinkWrap: true,
            physics: const NeverScrollableScrollPhysics(),
            itemCount: _badges.length,
            gridDelegate: const SliverGridDelegateWithFixedCrossAxisCount(
              crossAxisCount: 2,
              crossAxisSpacing: 12,
              mainAxisSpacing: 12,
              childAspectRatio: 0.90,
            ),
            itemBuilder: (_, idx) => _badgeCard(_badges[idx]),
          ),
        ],
      ),
    );
  }

  Widget _miniMetric(String label, String value, Color color) {
    return Expanded(
      child: Container(
        padding: const EdgeInsets.all(12),
        decoration: BoxDecoration(
          color: GreenColors.surfaceDark,
          borderRadius: BorderRadius.circular(14),
          border: Border.all(color: GreenColors.cardBorder),
        ),
        child: Column(
          crossAxisAlignment: CrossAxisAlignment.start,
          children: [
            Text(label, style: const TextStyle(color: GreenColors.textSecondary, fontSize: 10)),
            const SizedBox(height: 4),
            Text(value, style: TextStyle(color: color, fontWeight: FontWeight.bold, fontSize: 14)),
          ],
        ),
      ),
    );
  }

  Widget _badgeCard(EcoBadgeModel badge) {
    final color = _tierColor(badge.tier);
    final unlocked = badge.unlocked;

    return Container(
      padding: const EdgeInsets.all(14),
      decoration: BoxDecoration(
        color: unlocked ? color.withValues(alpha: 0.1) : GreenColors.surfaceDark,
        borderRadius: BorderRadius.circular(16),
        border: Border.all(
          color: unlocked ? color.withValues(alpha: 0.6) : GreenColors.cardBorder,
        ),
      ),
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.start,
        children: [
          Row(
            mainAxisAlignment: MainAxisAlignment.spaceBetween,
            children: [
              Container(
                padding: const EdgeInsets.all(8),
                decoration: BoxDecoration(
                  color: (unlocked ? color : GreenColors.textSecondary).withValues(alpha: 0.16),
                  borderRadius: BorderRadius.circular(12),
                ),
                child: Icon(
                  _badgeIcon(badge.category),
                  color: unlocked ? color : GreenColors.textSecondary,
                  size: 20,
                ),
              ),
              Icon(
                unlocked ? Icons.verified_rounded : Icons.lock_outline_rounded,
                color: unlocked ? GreenColors.primaryEmerald : GreenColors.textSecondary,
                size: 18,
              ),
            ],
          ),
          const SizedBox(height: 10),
          Text(
            badge.name,
            maxLines: 1,
            overflow: TextOverflow.ellipsis,
            style: TextStyle(
              color: unlocked ? Colors.white : GreenColors.textSecondary,
              fontWeight: FontWeight.bold,
              fontSize: 13,
            ),
          ),
          const SizedBox(height: 4),
          Expanded(
            child: Text(
              badge.description,
              maxLines: 3,
              overflow: TextOverflow.ellipsis,
              style: const TextStyle(color: GreenColors.textSecondary, fontSize: 11),
            ),
          ),
          const SizedBox(height: 6),
          ClipRRect(
            borderRadius: BorderRadius.circular(4),
            child: LinearProgressIndicator(
              value: (badge.progressPercent / 100.0).clamp(0.0, 1.0),
              minHeight: 5,
              backgroundColor: GreenColors.backgroundDark,
              valueColor: AlwaysStoppedAnimation<Color>(
                unlocked ? GreenColors.primaryEmerald : color,
              ),
            ),
          ),
          const SizedBox(height: 4),
          Text(
            unlocked ? 'Đã mở khóa ✓' : '${badge.progressPercent.toStringAsFixed(0)}%',
            style: TextStyle(
              color: unlocked ? GreenColors.primaryEmerald : GreenColors.textSecondary,
              fontSize: 10,
              fontWeight: FontWeight.w600,
            ),
          ),
        ],
      ),
    );
  }

  Color _tierColor(String tier) {
    switch (tier.toUpperCase()) {
      case 'PLATINUM':
        return GreenColors.electricCyan;
      case 'GOLD':
        return GreenColors.accentGold;
      case 'SILVER':
        return const Color(0xFFCBD5E1);
      default:
        return GreenColors.primaryEmerald;
    }
  }

  IconData _badgeIcon(String category) {
    switch (category.toUpperCase()) {
      case 'CO2':
        return Icons.eco_rounded;
      case 'DISTANCE':
        return Icons.route_rounded;
      case 'STREAK':
        return Icons.local_fire_department_rounded;
      case 'REDEMPTION':
        return Icons.forest_rounded;
      default:
        return Icons.electric_scooter_rounded;
    }
  }
}
