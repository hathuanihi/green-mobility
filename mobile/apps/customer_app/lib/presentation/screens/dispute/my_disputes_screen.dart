import 'package:flutter/material.dart';
import 'package:core_model/core_model.dart';
import 'package:core_network/core_network.dart';

class MyDisputesScreen extends StatefulWidget {
  final DisputeApi disputeApi;

  const MyDisputesScreen({super.key, required this.disputeApi});

  @override
  State<MyDisputesScreen> createState() => _MyDisputesScreenState();
}

class _MyDisputesScreenState extends State<MyDisputesScreen> {
  late Future<List<TripDisputeModel>> _future;

  @override
  void initState() {
    super.initState();
    _future = widget.disputeApi.getMyDisputes();
  }

  Future<void> _reload() async {
    setState(() {
      _future = widget.disputeApi.getMyDisputes();
    });
    await _future;
  }

  @override
  Widget build(BuildContext context) {
    return Scaffold(
      backgroundColor: const Color(0xFF020617),
      appBar: AppBar(
        backgroundColor: const Color(0xFF0F172A),
        title: const Text('Khiếu nại của tôi'),
        actions: [
          IconButton(
            icon: const Icon(Icons.refresh_rounded),
            onPressed: _reload,
          ),
        ],
      ),
      body: RefreshIndicator(
        onRefresh: _reload,
        child: FutureBuilder<List<TripDisputeModel>>(
          future: _future,
          builder: (context, snapshot) {
            if (snapshot.connectionState == ConnectionState.waiting) {
              return const Center(child: CircularProgressIndicator());
            }
            final items = snapshot.data ?? [];
            if (items.isEmpty) {
              return ListView(
                children: const [
                  SizedBox(height: 160),
                  Center(
                    child: Text('Bạn chưa có khiếu nại nào.', style: TextStyle(color: Colors.white54)),
                  ),
                ],
              );
            }
            return ListView.separated(
              padding: const EdgeInsets.all(16),
              itemCount: items.length,
              separatorBuilder: (_, __) => const SizedBox(height: 10),
              itemBuilder: (_, idx) {
                final d = items[idx];
                return Container(
                  padding: const EdgeInsets.all(14),
                  decoration: BoxDecoration(
                    color: const Color(0xFF0F172A),
                    borderRadius: BorderRadius.circular(14),
                    border: Border.all(color: Colors.white12),
                  ),
                  child: Column(
                    crossAxisAlignment: CrossAxisAlignment.start,
                    children: [
                      Row(
                        mainAxisAlignment: MainAxisAlignment.spaceBetween,
                        children: [
                          Text(
                            d.disputeCode,
                            style: const TextStyle(
                              color: Color(0xFF10B981),
                              fontWeight: FontWeight.bold,
                              fontSize: 13,
                            ),
                          ),
                          Text(
                            d.status,
                            style: const TextStyle(color: Colors.amber, fontSize: 11, fontWeight: FontWeight.w600),
                          ),
                        ],
                      ),
                      const SizedBox(height: 6),
                      Text(d.description, style: const TextStyle(color: Colors.white70, fontSize: 13)),
                      if (d.refundAmountVnd > 0) ...[
                        const SizedBox(height: 6),
                        Text(
                          'Đã hoàn tiền: ${d.refundAmountVnd.round()} đ',
                          style: const TextStyle(color: Color(0xFF38BDF8), fontSize: 12, fontWeight: FontWeight.w600),
                        ),
                      ],
                      if (d.compensationEcoPoints > 0) ...[
                        const SizedBox(height: 4),
                        Text(
                          'Đền bù thiện chí: +${d.compensationEcoPoints} EcoPoints',
                          style: const TextStyle(color: Color(0xFFFBBF24), fontSize: 12, fontWeight: FontWeight.w600),
                        ),
                      ],
                      if (d.resolutionNote != null) ...[
                        const SizedBox(height: 8),
                        Text(
                          'Phản hồi: ${d.resolutionNote}',
                          style: const TextStyle(color: Color(0xFF34D399), fontSize: 12),
                        ),
                      ],
                    ],
                  ),
                );
              },
            );
          },
        ),
      ),
    );
  }
}
