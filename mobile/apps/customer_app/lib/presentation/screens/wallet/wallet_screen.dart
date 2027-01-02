import 'dart:async';
import 'package:core_model/core_model.dart';
import 'package:core_network/core_network.dart';
import 'package:core_ui/core_ui.dart';
import 'package:flutter/material.dart';
import 'package:flutter/services.dart';
import 'package:url_launcher/url_launcher.dart';

class WalletScreen extends StatefulWidget {
  final WalletApi walletApi;
  final IncentiveApi? incentiveApi;
  final int refreshTick;

  const WalletScreen({
    super.key,
    required this.walletApi,
    this.incentiveApi,
    this.refreshTick = 0,
  });

  @override
  State<WalletScreen> createState() => _WalletScreenState();
}

class _WalletScreenState extends State<WalletScreen> with WidgetsBindingObserver {
  static const _browserChannel = MethodChannel('com.greenmobility/browser');

  WalletBalanceModel? _balance;
  IncentiveSummaryModel? _incentiveSummary;
  List<WalletTransactionModel> _transactions = [];
  List<IncentiveLedgerEntryModel> _incentiveEntries = [];

  bool _isLoadingBalance = true;
  int _historyTabIndex = 0; // 0: VND, 1: PCC & Eco-Points
  Timer? _topupPollTimer;
  String? _activeTopupId;
  int _activeTopupAmount = 0;
  bool _topupDialogOpen = false;

  @override
  void initState() {
    super.initState();
    WidgetsBinding.instance.addObserver(this);
    _loadAll();
  }

  @override
  void dispose() {
    _topupPollTimer?.cancel();
    WidgetsBinding.instance.removeObserver(this);
    super.dispose();
  }

  @override
  void didChangeAppLifecycleState(AppLifecycleState state) {
    if (state == AppLifecycleState.resumed) {
      if (_activeTopupId != null) {
        _checkActiveTopupStatus();
      } else {
        _loadAll(silent: true);
      }
    }
  }

  @override
  void didUpdateWidget(covariant WalletScreen oldWidget) {
    super.didUpdateWidget(oldWidget);
    if (oldWidget.refreshTick != widget.refreshTick) {
      _loadAll(silent: true);
    }
  }

  Future<void> _loadAll({bool silent = false}) async {
    if (!silent) {
      setState(() => _isLoadingBalance = true);
    }
    try {
      final futures = <Future<dynamic>>[
        widget.walletApi.getBalance(),
        widget.walletApi.getTransactions(limit: 20),
        if (widget.incentiveApi != null) widget.incentiveApi!.getSummary(),
        if (widget.incentiveApi != null) widget.incentiveApi!.getLedgerHistory(limit: 20),
      ];
      final res = await Future.wait(futures);
      if (mounted) {
        setState(() {
          _balance = res[0] as WalletBalanceModel;
          _transactions = (res[1] as WalletTransactionsCursorResponse).items;
          if (widget.incentiveApi != null) {
            _incentiveSummary = res[2] as IncentiveSummaryModel;
            _incentiveEntries = (res[3] as IncentiveLedgerPageModel).items;
          }
          _isLoadingBalance = false;
        });
      }
    } catch (_) {
      if (mounted) setState(() => _isLoadingBalance = false);
    }
  }

  void _showTopupSheet() {
    int selectedAmount = 100000;
    String selectedGateway = 'VNPAY';
    final List<int> presets = [50000, 100000, 200000, 500000, 1000000];

    showModalBottomSheet(
      context: context,
      isScrollControlled: true,
      backgroundColor: GreenColors.surfaceDark,
      shape: const RoundedRectangleBorder(
        borderRadius: BorderRadius.vertical(top: Radius.circular(24)),
      ),
      builder: (ctx) => StatefulBuilder(
        builder: (context, setModalState) => Padding(
          padding: const EdgeInsets.fromLTRB(20, 20, 20, 32),
          child: Column(
            mainAxisSize: MainAxisSize.min,
            crossAxisAlignment: CrossAxisAlignment.start,
            children: [
              const Text('Nạp tiền vào Ví Xanh', style: TextStyle(fontSize: 18, fontWeight: FontWeight.bold, color: Colors.white)),
              const SizedBox(height: 16),
              Wrap(
                spacing: 8,
                runSpacing: 8,
                children: presets.map((amt) {
                  final active = selectedAmount == amt;
                  return ChoiceChip(
                    label: Text(GreenFormatters.currencyVnd(amt.toDouble())),
                    selected: active,
                    selectedColor: GreenColors.primaryEmerald,
                    backgroundColor: GreenColors.cardDark,
                    labelStyle: TextStyle(
                      color: active ? GreenColors.backgroundDark : Colors.white,
                      fontWeight: FontWeight.bold,
                    ),
                    onSelected: (_) => setModalState(() => selectedAmount = amt),
                  );
                }).toList(),
              ),
              const SizedBox(height: 18),
              Row(
                children: [
                  Expanded(
                    child: _gatewayOption(
                      'VNPay QR',
                      selectedGateway == 'VNPAY',
                      () => setModalState(() => selectedGateway = 'VNPAY'),
                    ),
                  ),
                  const SizedBox(width: 12),
                  Expanded(
                    child: _gatewayOption(
                      'Ví MoMo',
                      selectedGateway == 'MOMO',
                      () => setModalState(() => selectedGateway = 'MOMO'),
                    ),
                  ),
                ],
              ),
              const SizedBox(height: 22),
              SizedBox(
                width: double.infinity,
                height: 48,
                child: ElevatedButton(
                  onPressed: () async {
                    Navigator.pop(ctx);
                    try {
                      final res = await widget.walletApi.initiateTopup(
                        selectedAmount,
                        selectedGateway,
                      );
                      if (mounted) {
                        await _startExternalGatewayTopup(res, selectedGateway);
                      }
                    } catch (e) {
                      if (mounted) {
                        ScaffoldMessenger.of(context).showSnackBar(
                          SnackBar(
                            content: Text(e.toString().replaceFirst('Exception: ', '')),
                            backgroundColor: GreenColors.errorRed,
                          ),
                        );
                      }
                    }
                  },
                  style: ElevatedButton.styleFrom(
                    backgroundColor: GreenColors.primaryEmerald,
                    foregroundColor: GreenColors.backgroundDark,
                    shape: RoundedRectangleBorder(borderRadius: BorderRadius.circular(12)),
                  ),
                  child: const Text('Tiếp tục thanh toán', style: TextStyle(fontWeight: FontWeight.bold)),
                ),
              ),
            ],
          ),
        ),
      ),
    );
  }

  Future<bool> _openExternalUrl(String url) async {
    final uri = Uri.tryParse(url);
    if (uri == null) return false;
    try {
      if (await launchUrl(uri, mode: LaunchMode.externalApplication)) {
        return true;
      }
    } catch (e) {
      debugPrint('[WalletScreen] url_launcher externalApplication error: $e');
    }
    try {
      if (await launchUrl(uri, mode: LaunchMode.platformDefault)) {
        return true;
      }
    } catch (e) {
      debugPrint('[WalletScreen] url_launcher platformDefault error: $e');
    }
    try {
      final opened = await _browserChannel.invokeMethod<bool>('openUrl', {'url': url});
      return opened == true;
    } catch (e) {
      debugPrint('[WalletScreen] native browserChannel error: $e');
      return false;
    }
  }

  Future<void> _startExternalGatewayTopup(TopupInitiateResponse res, String gateway) async {
    _topupPollTimer?.cancel();
    _activeTopupId = res.topupId;
    _activeTopupAmount = res.amountVnd;

    // Tự động chuyển hướng trình duyệt sang cổng VNPay / MoMo
    final launched = res.payUrl.isNotEmpty ? await _openExternalUrl(res.payUrl) : false;
    if (!mounted) return;

    if (!launched) {
      ScaffoldMessenger.of(context).showSnackBar(
        const SnackBar(
          content: Text('Không tự mở được trình duyệt — bạn có thể sao chép liên kết bên dưới để thanh toán.'),
          backgroundColor: GreenColors.errorRed,
        ),
      );
    }

    // Polling mỗi 2 giây chờ kết quả thanh toán thực từ VNPay return/IPN
    _topupPollTimer = Timer.periodic(const Duration(seconds: 2), (_) => _checkActiveTopupStatus());

    _topupDialogOpen = true;
    await showDialog<void>(
      context: context,
      barrierDismissible: false,
      builder: (dialogCtx) => AlertDialog(
        backgroundColor: GreenColors.surfaceDark,
        shape: RoundedRectangleBorder(
          borderRadius: BorderRadius.circular(20),
          side: const BorderSide(color: GreenColors.cardBorder),
        ),
        title: Row(
          children: [
            const SizedBox(
              width: 20,
              height: 20,
              child: CircularProgressIndicator(strokeWidth: 2.5, color: GreenColors.primaryEmerald),
            ),
            const SizedBox(width: 12),
            Expanded(
              child: Text(
                'Đang chờ thanh toán ${gateway == 'VNPAY' ? 'VNPay' : 'MoMo'}',
                style: const TextStyle(color: Colors.white, fontSize: 16, fontWeight: FontWeight.bold),
              ),
            ),
          ],
        ),
        content: Column(
          mainAxisSize: MainAxisSize.min,
          crossAxisAlignment: CrossAxisAlignment.start,
          children: [
            Container(
              width: double.infinity,
              padding: const EdgeInsets.all(14),
              decoration: BoxDecoration(
                color: GreenColors.cardDark,
                borderRadius: BorderRadius.circular(14),
                border: Border.all(color: GreenColors.primaryEmerald.withValues(alpha: 0.35)),
              ),
              child: Column(
                crossAxisAlignment: CrossAxisAlignment.start,
                children: [
                  const Text('SỐ TIỀN NẠP VÍ XANH', style: TextStyle(color: GreenColors.textSecondary, fontSize: 10, fontWeight: FontWeight.bold)),
                  const SizedBox(height: 4),
                  Text(
                    GreenFormatters.currencyVnd(res.amountVnd.toDouble()),
                    style: const TextStyle(color: GreenColors.primaryEmerald, fontSize: 22, fontWeight: FontWeight.w900),
                  ),
                ],
              ),
            ),
            const SizedBox(height: 12),
            const Text(
              'Hoàn tất thanh toán bằng tài khoản test trên trang VNPay Sandbox. Sau khi xác thực thành công, trình duyệt sẽ tự động quay lại ứng dụng và cập nhật số dư Ví Xanh.',
              style: TextStyle(color: Colors.white70, fontSize: 12, height: 1.45),
            ),
            const SizedBox(height: 12),
            Row(
              children: [
                Expanded(
                  child: OutlinedButton.icon(
                    onPressed: () => _openExternalUrl(res.payUrl),
                    icon: const Icon(Icons.open_in_browser_rounded, size: 16, color: GreenColors.electricCyan),
                    label: const Text('Mở lại VNPay', style: TextStyle(fontSize: 12, color: GreenColors.electricCyan)),
                    style: OutlinedButton.styleFrom(
                      side: const BorderSide(color: GreenColors.electricCyan),
                      shape: RoundedRectangleBorder(borderRadius: BorderRadius.circular(10)),
                    ),
                  ),
                ),
                const SizedBox(width: 8),
                IconButton(
                  tooltip: 'Sao chép link thanh toán',
                  onPressed: () {
                    Clipboard.setData(ClipboardData(text: res.payUrl));
                    ScaffoldMessenger.of(context).showSnackBar(
                      const SnackBar(content: Text('Đã sao chép liên kết VNPay')),
                    );
                  },
                  icon: const Icon(Icons.copy_rounded, color: GreenColors.textSecondary, size: 20),
                ),
              ],
            ),
          ],
        ),
        actions: [
          TextButton(
            onPressed: () {
              _stopTopupPolling();
              Navigator.pop(dialogCtx);
            },
            child: const Text('Đóng', style: TextStyle(color: GreenColors.textSecondary)),
          ),
          ElevatedButton(
            onPressed: _checkActiveTopupStatus,
            style: ElevatedButton.styleFrom(
              backgroundColor: GreenColors.primaryEmerald,
              foregroundColor: GreenColors.backgroundDark,
              shape: RoundedRectangleBorder(borderRadius: BorderRadius.circular(10)),
            ),
            child: const Text('Kiểm tra ngay', style: TextStyle(fontWeight: FontWeight.bold)),
          ),
        ],
      ),
    );
    _topupDialogOpen = false;
    _stopTopupPolling();
  }

  void _stopTopupPolling() {
    _topupPollTimer?.cancel();
    _topupPollTimer = null;
    _activeTopupId = null;
  }

  Future<void> _checkActiveTopupStatus() async {
    final topupId = _activeTopupId;
    if (topupId == null || !mounted) return;
    try {
      final status = await widget.walletApi.getTopupStatus(topupId);
      if (!mounted || _activeTopupId != topupId) return;

      if (status == 'PAID') {
        final creditedAmount = _activeTopupAmount;
        _stopTopupPolling();
        if (_topupDialogOpen && Navigator.of(context).canPop()) {
          Navigator.of(context).pop();
        }
        ScaffoldMessenger.of(context).showSnackBar(
          SnackBar(
            content: Text('Nạp thành công +${GreenFormatters.currencyVnd(creditedAmount.toDouble())} qua VNPay!'),
            backgroundColor: GreenColors.primaryDark,
          ),
        );
        await _loadAll();
      } else if (status == 'FAILED' || status == 'EXPIRED') {
        _stopTopupPolling();
        if (_topupDialogOpen && Navigator.of(context).canPop()) {
          Navigator.of(context).pop();
        }
        ScaffoldMessenger.of(context).showSnackBar(
          const SnackBar(
            content: Text('Giao dịch thanh toán VNPay đã bị hủy hoặc hết hạn.'),
            backgroundColor: GreenColors.errorRed,
          ),
        );
      }
    } catch (_) {}
  }

  void _showConvertPccDialog() {
    if (_incentiveSummary == null || widget.incentiveApi == null) return;
    final ctrl = TextEditingController(
      text: _incentiveSummary!.pccConvertMin.toStringAsFixed(2),
    );
    bool converting = false;

    showModalBottomSheet(
      context: context,
      isScrollControlled: true,
      backgroundColor: GreenColors.surfaceDark,
      shape: const RoundedRectangleBorder(borderRadius: BorderRadius.vertical(top: Radius.circular(24))),
      builder: (ctx) => StatefulBuilder(
        builder: (context, setModalState) => Padding(
          padding: EdgeInsets.fromLTRB(20, 20, 20, MediaQuery.of(ctx).viewInsets.bottom + 24),
          child: Column(
            mainAxisSize: MainAxisSize.min,
            crossAxisAlignment: CrossAxisAlignment.start,
            children: [
              const Text('Quy đổi Tín chỉ Carbon → VNĐ', style: TextStyle(fontSize: 18, fontWeight: FontWeight.bold, color: Colors.white)),
              const SizedBox(height: 6),
              Text(
                'Tỷ giá trợ giá: ${GreenFormatters.currencyVnd(_incentiveSummary!.pccToVndRateVnd.toDouble())} / 1 PCC\nTối thiểu ${_incentiveSummary!.pccConvertMin} PCC • Trần tháng còn lại: ${GreenFormatters.pcc(_incentiveSummary!.remainingMonthlyCap)}',
                style: const TextStyle(color: GreenColors.textSecondary, fontSize: 12),
              ),
              const SizedBox(height: 16),
              TextField(
                controller: ctrl,
                keyboardType: const TextInputType.numberWithOptions(decimal: true),
                style: const TextStyle(color: Colors.white, fontWeight: FontWeight.bold),
                decoration: InputDecoration(
                  labelText: 'Số lượng PCC muốn quy đổi',
                  labelStyle: const TextStyle(color: GreenColors.textSecondary),
                  filled: true,
                  fillColor: GreenColors.cardDark,
                  border: OutlineInputBorder(borderRadius: BorderRadius.circular(14)),
                ),
              ),
              const SizedBox(height: 18),
              SizedBox(
                width: double.infinity,
                height: 48,
                child: ElevatedButton(
                  onPressed: converting
                      ? null
                      : () async {
                          final amount = double.tryParse(ctrl.text.trim()) ?? 0.0;
                          if (amount <= 0) return;
                          setModalState(() => converting = true);
                          try {
                            final res = await widget.incentiveApi!.convertPccToVnd(amount);
                            if (mounted) {
                              Navigator.pop(ctx);
                              ScaffoldMessenger.of(context).showSnackBar(
                                SnackBar(
                                  content: Text('Đã nhận +${GreenFormatters.currencyVnd(res.vndCredited.toDouble())} vào Ví Xanh!'),
                                  backgroundColor: GreenColors.primaryDark,
                                ),
                              );
                              await _loadAll();
                            }
                          } catch (e) {
                            setModalState(() => converting = false);
                            if (mounted) {
                              ScaffoldMessenger.of(context).showSnackBar(
                                SnackBar(content: Text(e.toString().replaceFirst('Exception: ', '')), backgroundColor: GreenColors.errorRed),
                              );
                            }
                          }
                        },
                  style: ElevatedButton.styleFrom(
                    backgroundColor: GreenColors.primaryEmerald,
                    foregroundColor: GreenColors.backgroundDark,
                    shape: RoundedRectangleBorder(borderRadius: BorderRadius.circular(14)),
                  ),
                  child: Text(converting ? 'Đang quy đổi...' : 'Xác nhận quy đổi', style: const TextStyle(fontWeight: FontWeight.bold)),
                ),
              ),
            ],
          ),
        ),
      ),
    );
  }

  Widget _gatewayOption(String title, bool active, VoidCallback onTap) {
    return GestureDetector(
      onTap: onTap,
      child: Container(
        padding: const EdgeInsets.symmetric(vertical: 14),
        decoration: BoxDecoration(
          color: active ? GreenColors.primaryEmerald.withValues(alpha: 0.15) : GreenColors.cardDark,
          borderRadius: BorderRadius.circular(12),
          border: Border.all(color: active ? GreenColors.primaryEmerald : GreenColors.cardBorder),
        ),
        child: Center(
          child: Text(
            title,
            style: TextStyle(color: active ? GreenColors.primaryEmerald : Colors.white, fontWeight: FontWeight.bold),
          ),
        ),
      ),
    );
  }

  @override
  Widget build(BuildContext context) {
    return Scaffold(
      backgroundColor: GreenColors.backgroundDark,
      appBar: AppBar(
        backgroundColor: GreenColors.backgroundDark,
        title: const Text('Ví Xanh & Tín chỉ Carbon', style: TextStyle(fontWeight: FontWeight.bold)),
        actions: [
          IconButton(onPressed: _loadAll, icon: const Icon(Icons.refresh_rounded, color: Colors.white70)),
        ],
      ),
      body: RefreshIndicator(
        onRefresh: _loadAll,
        child: ListView(
          padding: const EdgeInsets.all(16),
          children: [
            Container(
              padding: const EdgeInsets.all(20),
              decoration: BoxDecoration(
                gradient: const LinearGradient(colors: [Color(0xFF065F46), Color(0xFF047857)]),
                borderRadius: BorderRadius.circular(20),
              ),
              child: Column(
                crossAxisAlignment: CrossAxisAlignment.start,
                children: [
                  const Text('Số dư Ví Xanh (VNĐ)', style: TextStyle(color: Color(0xFFD1FAE5), fontSize: 13)),
                  const SizedBox(height: 6),
                  Text(
                    _isLoadingBalance
                        ? '...'
                        : GreenFormatters.currencyVnd((_balance?.availableBalanceVnd ?? 0).toDouble()),
                    style: const TextStyle(color: Colors.white, fontSize: 28, fontWeight: FontWeight.w900),
                  ),
                  const SizedBox(height: 16),
                  ElevatedButton.icon(
                    onPressed: _showTopupSheet,
                    icon: const Icon(Icons.add_circle_outline, size: 18),
                    label: const Text('Nạp tiền Ví Xanh', style: TextStyle(fontWeight: FontWeight.bold)),
                    style: ElevatedButton.styleFrom(
                      backgroundColor: Colors.white,
                      foregroundColor: const Color(0xFF047857),
                      shape: RoundedRectangleBorder(borderRadius: BorderRadius.circular(12)),
                    ),
                  ),
                ],
              ),
            ),
            if (_incentiveSummary != null) ...[
              const SizedBox(height: 14),
              Container(
                padding: const EdgeInsets.all(18),
                decoration: BoxDecoration(
                  color: GreenColors.surfaceDark,
                  borderRadius: BorderRadius.circular(20),
                  border: Border.all(color: GreenColors.cardBorder),
                ),
                child: Column(
                  children: [
                    Row(
                      children: [
                        Expanded(
                          child: Column(
                            crossAxisAlignment: CrossAxisAlignment.start,
                            children: [
                              const Text('TÍN CHỈ CARBON (PCC)', style: TextStyle(color: GreenColors.textSecondary, fontSize: 11)),
                              const SizedBox(height: 4),
                              Text(
                                GreenFormatters.pcc(_incentiveSummary!.pccBalance),
                                style: const TextStyle(color: GreenColors.primaryEmerald, fontSize: 18, fontWeight: FontWeight.bold),
                              ),
                            ],
                          ),
                        ),
                        Expanded(
                          child: Column(
                            crossAxisAlignment: CrossAxisAlignment.end,
                            children: [
                              const Text('ĐIỂM XANH (ECO-PTS)', style: TextStyle(color: GreenColors.textSecondary, fontSize: 11)),
                              const SizedBox(height: 4),
                              Text(
                                GreenFormatters.ecoPoints(_incentiveSummary!.ecoPointsBalance),
                                style: const TextStyle(color: GreenColors.accentGold, fontSize: 18, fontWeight: FontWeight.bold),
                              ),
                            ],
                          ),
                        ),
                      ],
                    ),
                    const SizedBox(height: 14),
                    SizedBox(
                      width: double.infinity,
                      child: OutlinedButton.icon(
                        onPressed: _incentiveSummary!.pccFrozen || _incentiveSummary!.redemptionsFrozen
                            ? null
                            : _showConvertPccDialog,
                        icon: const Icon(Icons.currency_exchange_rounded, color: GreenColors.electricCyan, size: 18),
                        label: Text(
                          _incentiveSummary!.pccFrozen
                              ? 'Ví Carbon đang bị đóng băng'
                              : 'Quy đổi PCC → VNĐ (${GreenFormatters.currencyVnd(_incentiveSummary!.pccToVndRateVnd.toDouble())}/PCC)',
                          style: const TextStyle(color: Colors.white, fontWeight: FontWeight.w600, fontSize: 12),
                        ),
                        style: OutlinedButton.styleFrom(
                          padding: const EdgeInsets.symmetric(vertical: 12),
                          side: const BorderSide(color: GreenColors.electricCyan),
                          shape: RoundedRectangleBorder(borderRadius: BorderRadius.circular(12)),
                        ),
                      ),
                    ),
                  ],
                ),
              ),
            ],
            const SizedBox(height: 18),
            Row(
              children: [
                Expanded(
                  child: _buildHistoryTabButton(
                    label: 'Biến động VNĐ',
                    selected: _historyTabIndex == 0,
                    onTap: () => setState(() => _historyTabIndex = 0),
                  ),
                ),
                const SizedBox(width: 8),
                Expanded(
                  child: _buildHistoryTabButton(
                    label: 'Sổ cái PCC & Điểm Xanh',
                    selected: _historyTabIndex == 1,
                    onTap: () => setState(() => _historyTabIndex = 1),
                  ),
                ),
              ],
            ),
            const SizedBox(height: 12),
            if (_historyTabIndex == 0)
              ..._transactions.map(_buildVndTxRow)
            else
              ..._incentiveEntries.map(_buildIncentiveTxRow),
          ],
        ),
      ),
    );
  }

  Widget _buildHistoryTabButton({
    required String label,
    required bool selected,
    required VoidCallback onTap,
  }) {
    return Material(
      color: selected ? GreenColors.primaryEmerald : GreenColors.surfaceDark,
      borderRadius: BorderRadius.circular(12),
      child: InkWell(
        onTap: onTap,
        borderRadius: BorderRadius.circular(12),
        child: Container(
          padding: const EdgeInsets.symmetric(horizontal: 10, vertical: 10),
          decoration: BoxDecoration(
            borderRadius: BorderRadius.circular(12),
            border: Border.all(
              color: selected ? GreenColors.primaryEmerald : GreenColors.cardBorder,
            ),
          ),
          child: Row(
            mainAxisAlignment: MainAxisAlignment.center,
            children: [
              if (selected) ...[
                const Icon(Icons.check_rounded, size: 15, color: GreenColors.backgroundDark),
                const SizedBox(width: 4),
              ],
              Flexible(
                child: Text(
                  label,
                  maxLines: 1,
                  overflow: TextOverflow.ellipsis,
                  textAlign: TextAlign.center,
                  style: TextStyle(
                    color: selected ? GreenColors.backgroundDark : Colors.white,
                    fontWeight: FontWeight.w600,
                    fontSize: 12.5,
                  ),
                ),
              ),
            ],
          ),
        ),
      ),
    );
  }

  Widget _buildVndTxRow(WalletTransactionModel tx) {
    final isIn = tx.isCredit;
    return Container(
      margin: const EdgeInsets.only(bottom: 10),
      padding: const EdgeInsets.all(14),
      decoration: BoxDecoration(
        color: GreenColors.surfaceDark,
        borderRadius: BorderRadius.circular(14),
        border: Border.all(color: GreenColors.cardBorder),
      ),
      child: Row(
        children: [
          Icon(isIn ? Icons.arrow_downward_rounded : Icons.arrow_upward_rounded,
              color: isIn ? GreenColors.primaryEmerald : GreenColors.errorRed, size: 20),
          const SizedBox(width: 12),
          Expanded(
            child: Column(
              crossAxisAlignment: CrossAxisAlignment.start,
              children: [
                Text(tx.description.isNotEmpty ? tx.description : tx.type,
                    style: const TextStyle(color: Colors.white, fontWeight: FontWeight.w600, fontSize: 13)),
                Text(tx.type, style: const TextStyle(color: GreenColors.textSecondary, fontSize: 11)),
              ],
            ),
          ),
          Text(
            '${isIn ? '+' : '-'}${GreenFormatters.currencyVnd(tx.amountVnd.toDouble())}',
            style: TextStyle(
              color: isIn ? GreenColors.primaryEmerald : GreenColors.errorRed,
              fontWeight: FontWeight.bold,
              fontSize: 14,
            ),
          ),
        ],
      ),
    );
  }

  Widget _buildIncentiveTxRow(IncentiveLedgerEntryModel e) {
    final isIn = e.isCredit;
    final valStr = e.currency == 'PCC'
        ? GreenFormatters.pcc(e.amount)
        : GreenFormatters.ecoPoints(e.amount.round());
    return Container(
      margin: const EdgeInsets.only(bottom: 10),
      padding: const EdgeInsets.all(14),
      decoration: BoxDecoration(
        color: GreenColors.surfaceDark,
        borderRadius: BorderRadius.circular(14),
        border: Border.all(color: GreenColors.cardBorder),
      ),
      child: Row(
        children: [
          Icon(Icons.eco_rounded, color: isIn ? GreenColors.primaryEmerald : GreenColors.accentGold, size: 20),
          const SizedBox(width: 12),
          Expanded(
            child: Column(
              crossAxisAlignment: CrossAxisAlignment.start,
              children: [
                Text(e.description.isNotEmpty ? e.description : e.transactionType,
                    style: const TextStyle(color: Colors.white, fontWeight: FontWeight.w600, fontSize: 13)),
                Text(e.currency, style: const TextStyle(color: GreenColors.textSecondary, fontSize: 11)),
              ],
            ),
          ),
          Text(
            '${isIn ? '+' : '-'}$valStr',
            style: TextStyle(
              color: isIn ? GreenColors.primaryEmerald : GreenColors.accentGold,
              fontWeight: FontWeight.bold,
              fontSize: 13,
            ),
          ),
        ],
      ),
    );
  }
}
