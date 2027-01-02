import 'package:flutter/material.dart';
import 'package:core_network/core_network.dart';

class TripDisputeSheet extends StatefulWidget {
  final String tripId;
  final DisputeApi disputeApi;

  const TripDisputeSheet({
    super.key,
    required this.tripId,
    required this.disputeApi,
  });

  @override
  State<TripDisputeSheet> createState() => _TripDisputeSheetState();
}

class _TripDisputeSheetState extends State<TripDisputeSheet> {
  String _category = 'OVERCHARGE';
  final _descCtrl = TextEditingController();
  bool _submitting = false;
  String? _errorText;

  static const _categories = <String, String>{
    'OVERCHARGE': 'Tính cước sai',
    'LONG_ROUTE': 'Tài xế đi đường vòng',
    'DRIVER_BEHAVIOR': 'Thái độ phục vụ',
    'LOST_ITEM': 'Để quên đồ',
    'PAYMENT_ISSUE': 'Lỗi thanh toán',
    'SAFETY': 'An toàn giao thông',
    'CARBON_MISMATCH': 'Sai lệch CO₂',
    'OTHER': 'Lý do khác',
  };

  @override
  void dispose() {
    _descCtrl.dispose();
    super.dispose();
  }

  Future<void> _submit() async {
    if (_descCtrl.text.trim().length < 10) {
      setState(() => _errorText = 'Vui lòng mô tả chi tiết ít nhất 10 ký tự.');
      return;
    }
    setState(() {
      _submitting = true;
      _errorText = null;
    });
    try {
      final created = await widget.disputeApi.createDispute(
        tripId: widget.tripId,
        category: _category,
        description: _descCtrl.text.trim(),
      );
      if (mounted) {
        Navigator.pop(context, created);
        ScaffoldMessenger.of(context).showSnackBar(
          SnackBar(
            content: Text('Đã gửi khiếu nại ${created.disputeCode} thành công!'),
            backgroundColor: const Color(0xFF065F46),
          ),
        );
      }
    } catch (e) {
      if (mounted) {
        setState(() {
          _errorText = ApiClient.extractErrorMessage(e);
        });
      }
    } finally {
      if (mounted) setState(() => _submitting = false);
    }
  }

  @override
  Widget build(BuildContext context) {
    return Container(
      padding: EdgeInsets.only(
        left: 20,
        right: 20,
        top: 20,
        bottom: MediaQuery.of(context).viewInsets.bottom + 20,
      ),
      decoration: const BoxDecoration(
        color: Color(0xFF0F172A),
        borderRadius: BorderRadius.vertical(top: Radius.circular(20)),
      ),
      child: Column(
        mainAxisSize: MainAxisSize.min,
        crossAxisAlignment: CrossAxisAlignment.start,
        children: [
          const Text(
            'Khiếu nại chuyến đi',
            style: TextStyle(color: Colors.white, fontSize: 16, fontWeight: FontWeight.bold),
          ),
          const SizedBox(height: 12),
          DropdownButtonFormField<String>(
            initialValue: _category,
            dropdownColor: const Color(0xFF1E293B),
            style: const TextStyle(color: Colors.white, fontSize: 13),
            decoration: const InputDecoration(
              labelText: 'Danh mục',
              labelStyle: TextStyle(color: Colors.white60),
              border: OutlineInputBorder(),
            ),
            items: _categories.entries
                .map((e) => DropdownMenuItem(value: e.key, child: Text(e.value)))
                .toList(),
            onChanged: (v) => setState(() => _category = v ?? 'OVERCHARGE'),
          ),
          const SizedBox(height: 12),
          TextField(
            controller: _descCtrl,
            maxLines: 3,
            style: const TextStyle(color: Colors.white, fontSize: 13),
            decoration: const InputDecoration(
              hintText: 'Mô tả chi tiết sự cố (tối thiểu 10 ký tự)…',
              hintStyle: TextStyle(color: Colors.white38),
              border: OutlineInputBorder(),
            ),
          ),
          if (_errorText != null) ...[
            const SizedBox(height: 10),
            Container(
              width: double.infinity,
              padding: const EdgeInsets.all(10),
              decoration: BoxDecoration(
                color: const Color(0x33EF4444),
                borderRadius: BorderRadius.circular(10),
                border: Border.all(color: const Color(0x88EF4444)),
              ),
              child: Text(
                _errorText!,
                style: const TextStyle(color: Colors.white, fontSize: 12),
              ),
            ),
          ],
          const SizedBox(height: 14),
          SizedBox(
            width: double.infinity,
            child: ElevatedButton(
              onPressed: _submitting ? null : _submit,
              style: ElevatedButton.styleFrom(
                backgroundColor: const Color(0xFF10B981),
                foregroundColor: Colors.black,
                padding: const EdgeInsets.symmetric(vertical: 14),
              ),
              child: Text(_submitting ? 'Đang gửi…' : 'Gửi khiếu nại', style: const TextStyle(fontWeight: FontWeight.bold)),
            ),
          ),
        ],
      ),
    );
  }
}
