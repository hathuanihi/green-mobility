library core_network;

export 'src/token_storage.dart';
export 'src/api_client.dart';
export 'src/auth_api.dart';
export 'src/driver_api.dart';
export 'src/trip_api.dart';
export 'src/payment_api.dart';
export 'src/wallet_api.dart';
export 'src/earnings_api.dart';
export 'src/carbon_api.dart';
export 'src/incentive_api.dart';
export 'src/gamification_api.dart';
export 'src/report_api.dart';
export 'src/dispute_api.dart';
export 'src/map_api.dart';
export 'src/notification_api.dart';
export 'src/stomp_service.dart';

class AppConfig {
  static const String defaultApiUrl = String.fromEnvironment(
    'API_BASE_URL',
    defaultValue: 'http://127.0.0.1:8080/api/v1',
  );
  static const String defaultWsUrl = String.fromEnvironment(
    'WS_BASE_URL',
    defaultValue: 'ws://127.0.0.1:8080/api/v1/ws-native',
  );
}
