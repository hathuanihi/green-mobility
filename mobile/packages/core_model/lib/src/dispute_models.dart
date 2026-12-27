class TripDisputeModel {
  final String id;
  final String disputeCode;
  final String tripId;
  final String? tripCode;
  final String category;
  final String description;
  final String status;
  final String priority;
  final String? resolutionNote;
  final double refundAmountVnd;
  final int compensationEcoPoints;
  final DateTime createdAt;

  const TripDisputeModel({
    required this.id,
    required this.disputeCode,
    required this.tripId,
    this.tripCode,
    required this.category,
    required this.description,
    required this.status,
    required this.priority,
    this.resolutionNote,
    this.refundAmountVnd = 0.0,
    this.compensationEcoPoints = 0,
    required this.createdAt,
  });

  factory TripDisputeModel.fromJson(Map<String, dynamic> json) {
    return TripDisputeModel(
      id: json['id']?.toString() ?? '',
      disputeCode: json['disputeCode']?.toString() ?? '',
      tripId: json['tripId']?.toString() ?? '',
      tripCode: json['tripCode']?.toString(),
      category: json['category']?.toString() ?? 'OTHER',
      description: json['description']?.toString() ?? '',
      status: json['status']?.toString() ?? 'OPEN',
      priority: json['priority']?.toString() ?? 'MEDIUM',
      resolutionNote: json['resolutionNote']?.toString(),
      refundAmountVnd: (json['refundAmountVnd'] is num)
          ? (json['refundAmountVnd'] as num).toDouble()
          : 0.0,
      compensationEcoPoints: (json['compensationEcoPoints'] is num)
          ? (json['compensationEcoPoints'] as num).toInt()
          : 0,
      createdAt: json['createdAt'] != null
          ? DateTime.tryParse(json['createdAt'].toString()) ?? DateTime.now()
          : DateTime.now(),
    );
  }
}
