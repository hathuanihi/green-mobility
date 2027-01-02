import 'dart:async';
import 'package:core_model/core_model.dart';
import 'package:core_network/core_network.dart';
import 'package:core_ui/core_ui.dart';
import 'package:flutter/material.dart';
import 'package:flutter/services.dart';
import 'package:url_launcher/url_launcher.dart';

class PaymentScreen extends StatefulWidget {
  final String tripId;
  final int amountVnd;
  final PaymentMethod initialMethod;
  final PaymentApi paymentApi;
  final VoidCallback onPaymentSuccess;

  const PaymentScreen({
    super.key,
    required this.tripId,
    required this.amountVnd,
    this.initialMethod = PaymentMethod.vnpay,
    required this.paymentApi,
    required this.onPaymentSuccess,
  });

  @override
  State<PaymentScreen> createState() => _PaymentScreenState();
}

class _PaymentScreenState extends State<PaymentScreen> with WidgetsBindingObserver {
  static const _browserChannel = MethodChannel('com.greenmobility/browser');

  late PaymentMethod _method;
  PaymentResponseModel? _paymentResponse;
  bool _isLoading = true;
  String? _errorMessage;
  Timer? _pollingTimer;
  bool _isSuccessHandled = false;
  bool _hasAutoLaunchedGateway = false;

  @override
  void initState() {
    super.initState();
    WidgetsBinding.instance.addObserver(this);
    _method = widget.initialMethod;
    _initiatePayment();
  }

  @override
  void dispose() {
    _pollingTimer?.cancel();
    WidgetsBinding.instance.removeObserver(this);
    super.dispose();
  }

  @override
  void didChangeAppLifecycleState(AppLifecycleState state) {
    if (state == AppLifecycleState.resumed && !_isSuccessHandled) {
      _checkPaymentStatus();
    }
  }

  Future<bool> _openExternalUrl(String url) async {
    final uri = Uri.tryParse(url);
    if (uri == null) return false;
    try {
      if (await launchUrl(uri, mode: LaunchMode.externalApplication)) {
        return true;
      }
    } catch (e) {
      debugPrint('[PaymentScreen] url_launcher externalApplication error: $e');
    }
    try {
      if (await launchUrl(uri, mode: LaunchMode.platformDefault)) {
        return true;
      }
    } catch (e) {
      debugPrint('[PaymentScreen] url_launcher platformDefault error: $e');
    }
    try {
      final opened = await _browserChannel.invokeMethod<bool>('openUrl', {'url': url});
      return opened == true;
    } catch (e) {
      debugPrint('[PaymentScreen] native browserChannel error: $e');
      return false;
    }
  }

  Future<void> _initiatePayment() async {
    setState(() {
      _isLoading = true;
      _errorMessage = null;
    });
    try {
      final res = await widget.paymentApi.settlePayment(
        widget.tripId,
        _method,
      );
      if (!mounted) return;
      setState(() {
        _paymentResponse = res;
        _isLoading = false;
      });
      if (res.status == PaymentStatus.paid) {
        _handleSuccess();
        return;
      }

      // Tự động mở Safari sang cổng VNPay / MoMo ngay khi nhận được payUrl
      if (!_hasAutoLaunchedGateway && res.payUrl != null && res.payUrl!.isNotEmpty) {
        _hasAutoLaunchedGateway = true;
        final opened = await _openExternalUrl(res.payUrl!);
        if (!opened && mounted) {
          ScaffoldMessenger.of(context).showSnackBar(
            const SnackBar(
              content: Text('Không tự mở được trình duyệt — hãy bấm nút "Mở cổng thanh toán" bên dưới.'),
              backgroundColor: GreenColors.errorRed,
            ),
          );
        }
      }

      _pollingTimer?.cancel();
      _pollingTimer = Timer.periodic(const Duration(seconds: 2), (_) => _checkPaymentStatus());
    } catch (e) {
      if (mounted) {
        setState(() {
          _errorMessage = ApiClient.extractErrorMessage(e);
          _isLoading = false;
        });
      }
    }
  }

  Future<void> _checkPaymentStatus() async {
    if (_paymentResponse == null || _isSuccessHandled) return;
    try {
      final statusRes = await widget.paymentApi.getPaymentStatus(_paymentResponse!.paymentId);
      if (!mounted) return;
      setState(() => _paymentResponse = statusRes);
      if (statusRes.status == PaymentStatus.paid) {
        _handleSuccess();
      } else if (statusRes.status == PaymentStatus.failed) {
        _pollingTimer?.cancel();
        setState(() => _errorMessage = 'Thanh toán VNPay thất bại hoặc đã bị hủy.');
      }
    } catch (_) {}
  }

  void _handleSuccess() {
    if (_isSuccessHandled) return;
    _isSuccessHandled = true;
    _pollingTimer?.cancel();
    widget.onPaymentSuccess();
  }

  @override
  Widget build(BuildContext context) {
    final payUrl = _paymentResponse?.payUrl;

    return Scaffold(
      backgroundColor: GreenColors.backgroundDark,
      appBar: AppBar(
        backgroundColor: GreenColors.backgroundDark,
        title: const Text('Thanh toán chuyến đi'),
        leading: IconButton(icon: const Icon(Icons.close), onPressed: () => Navigator.pop(context)),
      ),
      body: SafeArea(
        child: _isLoading
            ? const Center(child: CircularProgressIndicator(color: GreenColors.primaryEmerald))
            : _errorMessage != null
                ? Padding(
                    padding: const EdgeInsets.all(24),
                    child: Column(
                      mainAxisAlignment: MainAxisAlignment.center,
                      children: [
                        const Icon(Icons.error_outline_rounded, color: GreenColors.errorRed, size: 56),
                        const SizedBox(height: 16),
                        Text(_errorMessage!, textAlign: TextAlign.center, style: const TextStyle(color: Colors.white70)),
                        const SizedBox(height: 20),
                        ElevatedButton(
                          onPressed: () {
                            _hasAutoLaunchedGateway = false;
                            _initiatePayment();
                          },
                          style: ElevatedButton.styleFrom(
                            backgroundColor: GreenColors.primaryEmerald,
                            foregroundColor: GreenColors.backgroundDark,
                          ),
                          child: const Text('Thử lại thanh toán', style: TextStyle(fontWeight: FontWeight.bold)),
                        ),
                      ],
                    ),
                  )
                : Padding(
                    padding: const EdgeInsets.all(20),
                    child: Column(
                      crossAxisAlignment: CrossAxisAlignment.stretch,
                      children: [
                        Container(
                          padding: const EdgeInsets.all(20),
                          decoration: BoxDecoration(
                            color: GreenColors.surfaceDark,
                            borderRadius: BorderRadius.circular(20),
                            border: Border.all(color: GreenColors.cardBorder),
                          ),
                          child: Column(
                            children: [
                              Text(
                                PaymentMethod.getLabel(_method.value),
                                style: const TextStyle(color: GreenColors.textSecondary, fontWeight: FontWeight.w600),
                              ),
                              const SizedBox(height: 8),
                              Text(
                                GreenFormatters.currencyVnd((_paymentResponse?.amountVnd ?? widget.amountVnd).toDouble()),
                                style: const TextStyle(color: GreenColors.primaryEmerald, fontSize: 30, fontWeight: FontWeight.w900),
                              ),
                              const SizedBox(height: 12),
                              const Row(
                                mainAxisAlignment: MainAxisAlignment.center,
                                children: [
                                  SizedBox(
                                    width: 14,
                                    height: 14,
                                    child: CircularProgressIndicator(strokeWidth: 2, color: GreenColors.electricCyan),
                                  ),
                                  SizedBox(width: 10),
                                  Text(
                                    'Đang chờ xác nhận từ cổng thanh toán...',
                                    style: TextStyle(color: GreenColors.electricCyan, fontWeight: FontWeight.w600, fontSize: 13),
                                  ),
                                ],
                              ),
                            ],
                          ),
                        ),
                        const SizedBox(height: 16),
                        Container(
                          padding: const EdgeInsets.all(14),
                          decoration: BoxDecoration(
                            color: GreenColors.cardDark,
                            borderRadius: BorderRadius.circular(14),
                            border: Border.all(color: GreenColors.cardBorder),
                          ),
                          child: const Text(
                            'Hoàn tất thanh toán bằng tài khoản test trên trang VNPay Sandbox. Sau khi xác thực thành công, trình duyệt sẽ tự động quay lại ứng dụng và xác nhận chuyến đi.',
                            style: TextStyle(color: Colors.white70, fontSize: 12, height: 1.45),
                          ),
                        ),
                        if (payUrl != null && payUrl.isNotEmpty) ...[
                          const SizedBox(height: 14),
                          Row(
                            children: [
                              Expanded(
                                child: OutlinedButton.icon(
                                  onPressed: () => _openExternalUrl(payUrl),
                                  icon: const Icon(Icons.open_in_browser_rounded, color: GreenColors.electricCyan),
                                  label: Text(
                                    'MỞ LẠI CỔNG ${_method == PaymentMethod.momo ? 'MOMO' : 'VNPAY'}',
                                    style: const TextStyle(color: GreenColors.electricCyan, fontWeight: FontWeight.bold),
                                  ),
                                  style: OutlinedButton.styleFrom(
                                    side: const BorderSide(color: GreenColors.electricCyan),
                                    padding: const EdgeInsets.symmetric(vertical: 14),
                                    shape: RoundedRectangleBorder(borderRadius: BorderRadius.circular(14)),
                                  ),
                                ),
                              ),
                              const SizedBox(width: 10),
                              IconButton(
                                tooltip: 'Sao chép liên kết thanh toán',
                                onPressed: () {
                                  Clipboard.setData(ClipboardData(text: payUrl));
                                  ScaffoldMessenger.of(context).showSnackBar(
                                    const SnackBar(content: Text('Đã sao chép liên kết thanh toán')),
                                  );
                                },
                                icon: const Icon(Icons.copy_rounded, color: GreenColors.textSecondary),
                              ),
                            ],
                          ),
                        ],
                        const Spacer(),
                        ElevatedButton(
                          onPressed: _checkPaymentStatus,
                          style: ElevatedButton.styleFrom(
                            backgroundColor: GreenColors.primaryEmerald,
                            foregroundColor: GreenColors.backgroundDark,
                            padding: const EdgeInsets.symmetric(vertical: 16),
                            shape: RoundedRectangleBorder(borderRadius: BorderRadius.circular(14)),
                          ),
                          child: const Text('KIỂM TRA TRẠNG THÁI THANH TOÁN', style: TextStyle(fontWeight: FontWeight.bold)),
                        ),
                      ],
                    ),
                  ),
      ),
    );
  }
}
