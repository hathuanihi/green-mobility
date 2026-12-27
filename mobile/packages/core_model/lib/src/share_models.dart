class TripShareLinkModel {
  final String tripId;
  final String shareToken;
  final String sharePath;
  final DateTime expiresAt;
  final int accessCount;

  const TripShareLinkModel({
    required this.tripId,
    required this.shareToken,
    required this.sharePath,
    required this.expiresAt,
    this.accessCount = 0,
  });

  factory TripShareLinkModel.fromJson(Map<String, dynamic> json) {
    return TripShareLinkModel(
      tripId: json['tripId']?.toString() ?? '',
      shareToken: json['shareToken']?.toString() ?? '',
      sharePath: json['sharePath']?.toString() ?? '',
      expiresAt: json['expiresAt'] != null
          ? DateTime.tryParse(json['expiresAt'].toString()) ?? DateTime.now()
          : DateTime.now(),
      accessCount: (json['accessCount'] is num)
          ? (json['accessCount'] as num).toInt()
          : 0,
    );
  }
}
