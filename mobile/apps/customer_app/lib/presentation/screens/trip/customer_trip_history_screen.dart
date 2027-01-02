import 'package:core_model/core_model.dart';
import 'package:core_network/core_network.dart';
import 'package:core_ui/core_ui.dart';
import 'package:flutter/material.dart';
import '../dispute/trip_dispute_sheet.dart';
import '../payment/impact_receipt_screen.dart';

class CustomerTripHistoryScreen extends StatefulWidget {
  final TripApi tripApi;
  final DisputeApi disputeApi;
  final CarbonApi carbonApi;

  const CustomerTripHistoryScreen({
    super.key,
    required this.tripApi,
    required this.disputeApi,
    required this.carbonApi,
  });

  @override
  State<CustomerTripHistoryScreen> createState() => _CustomerTripHistoryScreenState();
}

class _CustomerTripHistoryScreenState extends State<CustomerTripHistoryScreen> {
  List<TripModel> _trips = [];
  bool _loading = true;
  String? _error;
  String _filter = 'ALL'; // ALL, COMPLETED, CANCELLED

  @override
  void initState() {
    super.initState();
    _loadHistory();
  }

  Future<void> _loadHistory() async {
    setState(() {
      _loading = true;
      _error = null;
    });
    try {
      final list = await widget.tripApi.getCustomerTripHistory(limit: 50);
      if (mounted) {
        setState(() {
          _trips = list;
          _loading = false;
        });
      }
    } catch (e) {
      if (mounted) {
        setState(() {
          _error = ApiClient.extractErrorMessage(e);
          _loading = false;
        });
      }
    }
  }

  List<TripModel> get _filteredTrips {
    if (_filter == 'ALL') return _trips;
    return _trips.where((t) => t.status.toUpperCase() == _filter).toList();
  }

  String _formatDate(String? iso) {
    if (iso == null || iso.isEmpty) return '';
    final dt = DateTime.tryParse(iso)?.toLocal();
    if (dt == null) return '';
    final hh = dt.hour.toString().padLeft(2, '0');
    final mm = dt.minute.toString().padLeft(2, '0');
    final dd = dt.day.toString().padLeft(2, '0');
    final mo = dt.month.toString().padLeft(2, '0');
    return '$hh:$mm • $dd/$mo/${dt.year}';
  }

  Color _statusColor(String status) {
    switch (status.toUpperCase()) {
      case 'COMPLETED':
        return GreenColors.primaryEmerald;
      case 'CANCELLED':
        return GreenColors.errorRed;
      case 'IN_TRIP':
        return GreenColors.accentGold;
      default:
        return GreenColors.electricCyan;
    }
  }

  void _openDisputeSheet(TripModel trip) {
    showModalBottomSheet<void>(
      context: context,
      isScrollControlled: true,
      backgroundColor: Colors.transparent,
      builder: (_) => TripDisputeSheet(
        tripId: trip.tripId,
        disputeApi: widget.disputeApi,
      ),
    );
  }

  void _openReceipt(TripModel trip) {
    Navigator.of(context).push(
      MaterialPageRoute(
        builder: (receiptCtx) => ImpactReceiptScreen(
          tripId: trip.tripId,
          carbonApi: widget.carbonApi,
          onDone: () => Navigator.of(receiptCtx).pop(),
        ),
      ),
    );
  }

  @override
  Widget build(BuildContext context) {
    final items = _filteredTrips;

    return Scaffold(
      backgroundColor: GreenColors.backgroundDark,
      appBar: AppBar(
        backgroundColor: GreenColors.backgroundDark,
        title: const Text('Lịch sử chuyến đi', style: TextStyle(fontWeight: FontWeight.bold)),
        actions: [
          IconButton(icon: const Icon(Icons.refresh_rounded), onPressed: _loadHistory),
        ],
      ),
      body: Column(
        children: [
          Padding(
            padding: const EdgeInsets.fromLTRB(16, 8, 16, 8),
            child: Row(
              children: [
                _filterChip('Tất cả', 'ALL'),
                const SizedBox(width: 8),
                _filterChip('Hoàn thành', 'COMPLETED'),
                const SizedBox(width: 8),
                _filterChip('Đã hủy', 'CANCELLED'),
              ],
            ),
          ),
          Expanded(
            child: RefreshIndicator(
              onRefresh: _loadHistory,
              child: _loading
                  ? const Center(child: CircularProgressIndicator(color: GreenColors.primaryEmerald))
                  : _error != null
                      ? ListView(
                          children: [
                            const SizedBox(height: 120),
                            Center(
                              child: Padding(
                                padding: const EdgeInsets.all(24),
                                child: Text(_error!, textAlign: TextAlign.center, style: const TextStyle(color: Colors.white70)),
                              ),
                            ),
                          ],
                        )
                      : items.isEmpty
                          ? ListView(
                              children: const [
                                SizedBox(height: 140),
                                Center(
                                  child: Text(
                                    'Chưa có chuyến đi nào trong mục này.',
                                    style: TextStyle(color: GreenColors.textSecondary),
                                  ),
                                ),
                              ],
                            )
                          : ListView.separated(
                              padding: const EdgeInsets.fromLTRB(16, 8, 16, 24),
                              itemCount: items.length,
                              separatorBuilder: (_, __) => const SizedBox(height: 12),
                              itemBuilder: (_, idx) => _buildTripCard(items[idx]),
                            ),
            ),
          ),
        ],
      ),
    );
  }

  Widget _filterChip(String label, String value) {
    final active = _filter == value;
    return Expanded(
      child: GestureDetector(
        onTap: () => setState(() => _filter = value),
        child: Container(
          padding: const EdgeInsets.symmetric(vertical: 10),
          decoration: BoxDecoration(
            color: active ? GreenColors.primaryEmerald : GreenColors.surfaceDark,
            borderRadius: BorderRadius.circular(12),
            border: Border.all(
              color: active ? GreenColors.primaryEmerald : GreenColors.cardBorder,
            ),
          ),
          child: Text(
            label,
            textAlign: TextAlign.center,
            style: TextStyle(
              fontSize: 12,
              fontWeight: FontWeight.bold,
              color: active ? GreenColors.backgroundDark : Colors.white70,
            ),
          ),
        ),
      ),
    );
  }

  Widget _buildTripCard(TripModel t) {
    final statusColor = _statusColor(t.status);
    final isCompleted = t.status.toUpperCase() == 'COMPLETED';
    final isBike = t.vehicleType.toUpperCase().contains('MOTORBIKE');
    final dateStr = _formatDate(t.requestedAt);

    return Container(
      padding: const EdgeInsets.all(16),
      decoration: BoxDecoration(
        color: GreenColors.surfaceDark,
        borderRadius: BorderRadius.circular(18),
        border: Border.all(color: GreenColors.cardBorder),
      ),
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.start,
        children: [
          Row(
            children: [
              Icon(
                isBike ? Icons.two_wheeler_rounded : Icons.electric_car_rounded,
                color: GreenColors.primaryEmerald,
                size: 20,
              ),
              const SizedBox(width: 8),
              Expanded(
                child: Column(
                  crossAxisAlignment: CrossAxisAlignment.start,
                  children: [
                    Text(
                      '#${t.tripCode}',
                      style: const TextStyle(color: Colors.white, fontWeight: FontWeight.bold, fontSize: 13),
                    ),
                    if (dateStr.isNotEmpty)
                      Text(dateStr, style: const TextStyle(color: GreenColors.textSecondary, fontSize: 11)),
                  ],
                ),
              ),
              Container(
                padding: const EdgeInsets.symmetric(horizontal: 10, vertical: 4),
                decoration: BoxDecoration(
                  color: statusColor.withValues(alpha: 0.15),
                  borderRadius: BorderRadius.circular(10),
                  border: Border.all(color: statusColor.withValues(alpha: 0.45)),
                ),
                child: Text(
                  TripStatus.getLabel(t.status),
                  style: TextStyle(color: statusColor, fontSize: 11, fontWeight: FontWeight.bold),
                ),
              ),
            ],
          ),
          const Divider(height: 18, color: Colors.white10),
          Row(
            crossAxisAlignment: CrossAxisAlignment.start,
            children: [
              const Icon(Icons.radio_button_checked, color: GreenColors.primaryEmerald, size: 14),
              const SizedBox(width: 8),
              Expanded(
                child: Text(
                  t.pickupAddress,
                  maxLines: 1,
                  overflow: TextOverflow.ellipsis,
                  style: const TextStyle(color: Colors.white, fontSize: 12),
                ),
              ),
            ],
          ),
          const SizedBox(height: 6),
          Row(
            crossAxisAlignment: CrossAxisAlignment.start,
            children: [
              const Icon(Icons.location_on, color: GreenColors.electricCyan, size: 14),
              const SizedBox(width: 8),
              Expanded(
                child: Text(
                  t.dropoffAddress,
                  maxLines: 1,
                  overflow: TextOverflow.ellipsis,
                  style: const TextStyle(color: Colors.white70, fontSize: 12),
                ),
              ),
            ],
          ),
          if (t.driver != null) ...[
            const SizedBox(height: 8),
            Text(
              'Tài xế: ${t.driver!.fullName} • ${t.driver!.licensePlate}',
              style: const TextStyle(color: GreenColors.textSecondary, fontSize: 11),
            ),
          ],
          if (t.status.toUpperCase() == 'CANCELLED' && t.cancelReason != null && t.cancelReason!.isNotEmpty) ...[
            const SizedBox(height: 6),
            Text(
              'Lý do hủy: ${t.cancelReason}',
              style: const TextStyle(color: GreenColors.errorRed, fontSize: 11),
            ),
          ],
          const SizedBox(height: 12),
          Row(
            mainAxisAlignment: MainAxisAlignment.spaceBetween,
            children: [
              Column(
                crossAxisAlignment: CrossAxisAlignment.start,
                children: [
                  Text(
                    GreenFormatters.currencyVnd(t.finalAmountVnd),
                    style: const TextStyle(color: GreenColors.primaryEmerald, fontWeight: FontWeight.w900, fontSize: 16),
                  ),
                  Text(
                    '${PaymentMethod.getLabel(t.paymentMethod)} • ${t.paymentStatus}',
                    style: const TextStyle(color: GreenColors.textSecondary, fontSize: 11),
                  ),
                ],
              ),
              if (t.co2SavedGrams > 0)
                Container(
                  padding: const EdgeInsets.symmetric(horizontal: 10, vertical: 5),
                  decoration: BoxDecoration(
                    color: GreenColors.primaryDark.withValues(alpha: 0.28),
                    borderRadius: BorderRadius.circular(10),
                  ),
                  child: Text(
                    '🌱 -${GreenFormatters.co2(t.co2SavedGrams)}',
                    style: const TextStyle(color: GreenColors.primaryEmerald, fontWeight: FontWeight.bold, fontSize: 11),
                  ),
                ),
            ],
          ),
          const SizedBox(height: 12),
          Row(
            children: [
              Expanded(
                child: OutlinedButton.icon(
                  onPressed: () => _openDisputeSheet(t),
                  icon: const Icon(Icons.flag_outlined, size: 16, color: GreenColors.accentGold),
                  label: const Text(
                    'Khiếu nại',
                    style: TextStyle(color: GreenColors.accentGold, fontWeight: FontWeight.bold, fontSize: 12),
                  ),
                  style: OutlinedButton.styleFrom(
                    padding: const EdgeInsets.symmetric(vertical: 10),
                    side: BorderSide(color: GreenColors.accentGold.withValues(alpha: 0.45)),
                    shape: RoundedRectangleBorder(borderRadius: BorderRadius.circular(10)),
                  ),
                ),
              ),
              if (isCompleted) ...[
                const SizedBox(width: 10),
                Expanded(
                  child: ElevatedButton.icon(
                    onPressed: () => _openReceipt(t),
                    icon: const Icon(Icons.verified_rounded, size: 16, color: GreenColors.backgroundDark),
                    label: const Text(
                      'Chứng nhận Xanh',
                      style: TextStyle(color: GreenColors.backgroundDark, fontWeight: FontWeight.bold, fontSize: 12),
                    ),
                    style: ElevatedButton.styleFrom(
                      backgroundColor: GreenColors.primaryEmerald,
                      padding: const EdgeInsets.symmetric(vertical: 10),
                      shape: RoundedRectangleBorder(borderRadius: BorderRadius.circular(10)),
                    ),
                  ),
                ),
              ],
            ],
          ),
        ],
      ),
    );
  }
}
