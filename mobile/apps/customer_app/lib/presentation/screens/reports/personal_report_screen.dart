import 'dart:math' as math;
import 'package:core_model/core_model.dart';
import 'package:core_network/core_network.dart';
import 'package:core_ui/core_ui.dart';
import 'package:flutter/material.dart';

class PersonalReportScreen extends StatefulWidget {
  final ReportApi reportApi;

  const PersonalReportScreen({super.key, required this.reportApi});

  @override
  State<PersonalReportScreen> createState() => _PersonalReportScreenState();
}

class _PersonalReportScreenState extends State<PersonalReportScreen> {
  String _period = 'WEEKLY';
  bool _isLoading = true;
  PersonalEsgReportModel? _report;

  @override
  void initState() {
    super.initState();
    _loadReport();
  }

  Future<void> _loadReport() async {
    setState(() => _isLoading = true);
    try {
      final data = await widget.reportApi.getPersonalReport(period: _period);
      if (mounted) {
        setState(() {
          _report = data;
          _isLoading = false;
        });
      }
    } catch (_) {
      if (mounted) setState(() => _isLoading = false);
    }
  }

  @override
  Widget build(BuildContext context) {
    final r = _report;
    return Scaffold(
      backgroundColor: GreenColors.backgroundDark,
      appBar: AppBar(
        backgroundColor: GreenColors.backgroundDark,
        title: const Text(
          'Báo cáo ESG Cá nhân',
          style: TextStyle(fontWeight: FontWeight.bold),
        ),
        actions: [
          IconButton(onPressed: _loadReport, icon: const Icon(Icons.refresh_rounded)),
        ],
      ),
      body: RefreshIndicator(
        onRefresh: _loadReport,
        child: _isLoading
            ? const Center(child: CircularProgressIndicator(color: GreenColors.primaryEmerald))
            : ListView(
                padding: const EdgeInsets.all(16),
                children: [
                  Row(
                    children: [
                      _periodChip('WEEKLY', '7 ngày'),
                      const SizedBox(width: 8),
                      _periodChip('MONTHLY', 'Tháng này'),
                      const SizedBox(width: 8),
                      _periodChip('YEARLY', 'Năm nay'),
                    ],
                  ),
                  const SizedBox(height: 16),

                  // Hero CO2 Summary Card
                  Container(
                    padding: const EdgeInsets.all(20),
                    decoration: BoxDecoration(
                      gradient: const LinearGradient(
                        colors: [Color(0xFF064E3B), Color(0xFF047857)],
                      ),
                      borderRadius: BorderRadius.circular(20),
                    ),
                    child: Column(
                      crossAxisAlignment: CrossAxisAlignment.start,
                      children: [
                        Row(
                          mainAxisAlignment: MainAxisAlignment.spaceBetween,
                          children: [
                            Text(
                              'TÁC ĐỘNG XANH • ${r?.periodLabel.toUpperCase() ?? ''}',
                              style: const TextStyle(
                                color: Color(0xFFA7F3D0),
                                fontSize: 11,
                                fontWeight: FontWeight.bold,
                              ),
                            ),
                            Container(
                              padding: const EdgeInsets.symmetric(horizontal: 8, vertical: 4),
                              decoration: BoxDecoration(
                                color: Colors.black26,
                                borderRadius: BorderRadius.circular(8),
                              ),
                              child: Text(
                                '${(r?.co2GrowthPercent ?? 0) >= 0 ? '+' : ''}${(r?.co2GrowthPercent ?? 0).toStringAsFixed(1)}%',
                                style: TextStyle(
                                  color: (r?.co2GrowthPercent ?? 0) >= 0
                                      ? GreenColors.primaryEmerald
                                      : GreenColors.errorRed,
                                  fontWeight: FontWeight.bold,
                                  fontSize: 11,
                                ),
                              ),
                            ),
                          ],
                        ),
                        const SizedBox(height: 10),
                        Text(
                          GreenFormatters.co2(r?.totalCo2SavedGrams ?? 0),
                          style: const TextStyle(
                            color: Colors.white,
                            fontSize: 30,
                            fontWeight: FontWeight.w900,
                          ),
                        ),
                        const SizedBox(height: 6),
                        Text(
                          '${r?.totalTrips ?? 0} chuyến xanh • ${(r?.totalDistanceKm ?? 0).toStringAsFixed(2)} km • +${GreenFormatters.pcc(r?.totalPccEarned ?? 0)}',
                          style: const TextStyle(color: Color(0xFFD1FAE5), fontSize: 12),
                        ),
                      ],
                    ),
                  ),
                  const SizedBox(height: 14),

                  // Equivalency Metrics
                  Row(
                    children: [
                      _equivCard('🌲', (r?.treeAbsorptionDaysEquiv ?? 0).toStringAsFixed(1), 'Ngày cây xanh', GreenColors.primaryEmerald),
                      const SizedBox(width: 10),
                      _equivCard('💡', (r?.ledBulbHoursEquiv ?? 0).toStringAsFixed(0), 'Giờ LED 10W', GreenColors.accentGold),
                      const SizedBox(width: 10),
                      _equivCard('🔋', (r?.smartphoneChargesEquiv ?? 0).toStringAsFixed(0), 'Lần sạc pin', GreenColors.electricCyan),
                    ],
                  ),
                  const SizedBox(height: 18),

                  // CO2 Trend Chart
                  Container(
                    padding: const EdgeInsets.all(16),
                    decoration: BoxDecoration(
                      color: GreenColors.surfaceDark,
                      borderRadius: BorderRadius.circular(18),
                      border: Border.all(color: GreenColors.cardBorder),
                    ),
                    child: Column(
                      crossAxisAlignment: CrossAxisAlignment.start,
                      children: [
                        const Text(
                          'Biểu đồ CO2 Cắt giảm theo thời gian',
                          style: TextStyle(color: Colors.white, fontWeight: FontWeight.bold, fontSize: 14),
                        ),
                        const SizedBox(height: 4),
                        const Text(
                          'Đơn vị: gram CO2 tiết kiệm so với xe xăng tương đương',
                          style: TextStyle(color: GreenColors.textSecondary, fontSize: 11),
                        ),
                        const SizedBox(height: 16),
                        _buildBarChart(r?.timeSeries ?? []),
                      ],
                    ),
                  ),
                  const SizedBox(height: 16),

                  // Vehicle Breakdown
                  Container(
                    padding: const EdgeInsets.all(16),
                    decoration: BoxDecoration(
                      color: GreenColors.surfaceDark,
                      borderRadius: BorderRadius.circular(18),
                      border: Border.all(color: GreenColors.cardBorder),
                    ),
                    child: Column(
                      crossAxisAlignment: CrossAxisAlignment.start,
                      children: [
                        const Text(
                          'Cơ cấu Phương tiện Xanh',
                          style: TextStyle(color: Colors.white, fontWeight: FontWeight.bold, fontSize: 14),
                        ),
                        const SizedBox(height: 12),
                        if ((r?.vehicleBreakdown ?? []).isEmpty)
                          const Text(
                            'Chưa có chuyến xe nào trong kỳ báo cáo này.',
                            style: TextStyle(color: GreenColors.textSecondary, fontSize: 12),
                          )
                        else
                          ...r!.vehicleBreakdown.map((v) => Padding(
                                padding: const EdgeInsets.only(bottom: 12),
                                child: Column(
                                  crossAxisAlignment: CrossAxisAlignment.start,
                                  children: [
                                    Row(
                                      mainAxisAlignment: MainAxisAlignment.spaceBetween,
                                      children: [
                                        Text(v.vehicleLabel,
                                            style: const TextStyle(color: Colors.white, fontWeight: FontWeight.w600, fontSize: 13)),
                                        Text(
                                          '${GreenFormatters.co2(v.co2SavedGrams)} (${v.sharePercent.toStringAsFixed(1)}%)',
                                          style: const TextStyle(color: GreenColors.primaryEmerald, fontWeight: FontWeight.bold, fontSize: 12),
                                        ),
                                      ],
                                    ),
                                    const SizedBox(height: 6),
                                    ClipRRect(
                                      borderRadius: BorderRadius.circular(6),
                                      child: LinearProgressIndicator(
                                        value: (v.sharePercent / 100.0).clamp(0.04, 1.0),
                                        minHeight: 7,
                                        backgroundColor: GreenColors.backgroundDark,
                                        valueColor: const AlwaysStoppedAnimation<Color>(GreenColors.electricCyan),
                                      ),
                                    ),
                                    const SizedBox(height: 4),
                                    Text(
                                      '${v.tripsCount} chuyến • ${v.distanceKm.toStringAsFixed(2)} km',
                                      style: const TextStyle(color: GreenColors.textSecondary, fontSize: 11),
                                    ),
                                  ],
                                ),
                              )),
                      ],
                    ),
                  ),
                ],
              ),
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
            _loadReport();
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

  Widget _equivCard(String emoji, String value, String label, Color color) {
    return Expanded(
      child: Container(
        padding: const EdgeInsets.all(12),
        decoration: BoxDecoration(
          color: GreenColors.surfaceDark,
          borderRadius: BorderRadius.circular(14),
          border: Border.all(color: GreenColors.cardBorder),
        ),
        child: Column(
          children: [
            Text(emoji, style: const TextStyle(fontSize: 20)),
            const SizedBox(height: 4),
            Text(value, style: TextStyle(color: color, fontWeight: FontWeight.w900, fontSize: 15)),
            const SizedBox(height: 2),
            Text(label,
                textAlign: TextAlign.center,
                style: const TextStyle(color: GreenColors.textSecondary, fontSize: 10)),
          ],
        ),
      ),
    );
  }

  Widget _buildBarChart(List<ReportTimeSeriesPointModel> points) {
    if (points.isEmpty) {
      return const SizedBox(
        height: 120,
        child: Center(
          child: Text('Chưa có dữ liệu biểu đồ', style: TextStyle(color: GreenColors.textSecondary)),
        ),
      );
    }

    // Show at most 12 evenly sampled or recent points so labels stay crisp
    final displayPoints = points.length > 12 ? points.sublist(points.length - 12) : points;
    final maxVal = displayPoints.fold<double>(
      1.0,
      (prev, el) => math.max(prev, el.co2SavedGrams),
    );

    return SizedBox(
      height: 150,
      child: Row(
        crossAxisAlignment: CrossAxisAlignment.end,
        children: displayPoints.map((pt) {
          final ratio = (pt.co2SavedGrams / maxVal).clamp(0.0, 1.0);
          final barHeight = math.max(6.0, ratio * 105.0);
          return Expanded(
            child: Padding(
              padding: const EdgeInsets.symmetric(horizontal: 2),
              child: Column(
                mainAxisAlignment: MainAxisAlignment.end,
                children: [
                  if (pt.co2SavedGrams > 0)
                    Text(
                      pt.co2SavedGrams >= 1000
                          ? '${(pt.co2SavedGrams / 1000).toStringAsFixed(1)}k'
                          : pt.co2SavedGrams.toStringAsFixed(0),
                      style: const TextStyle(color: GreenColors.primaryEmerald, fontSize: 9, fontWeight: FontWeight.bold),
                    ),
                  const SizedBox(height: 4),
                  Container(
                    height: barHeight,
                    decoration: BoxDecoration(
                      gradient: LinearGradient(
                        begin: Alignment.bottomCenter,
                        end: Alignment.topCenter,
                        colors: pt.co2SavedGrams > 0
                            ? const [Color(0xFF059669), Color(0xFF34D399)]
                            : const [Color(0xFF1E293B), Color(0xFF334155)],
                      ),
                      borderRadius: BorderRadius.circular(5),
                    ),
                  ),
                  const SizedBox(height: 6),
                  Text(
                    pt.label,
                    maxLines: 1,
                    overflow: TextOverflow.clip,
                    style: const TextStyle(color: GreenColors.textSecondary, fontSize: 9),
                  ),
                ],
              ),
            ),
          );
        }).toList(),
      ),
    );
  }
}
