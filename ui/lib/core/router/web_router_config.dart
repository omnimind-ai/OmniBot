import 'package:go_router/go_router.dart';

/// The LAN client mounts the shared chat widgets directly. Do not register
/// native settings, onboarding or other Android-only pages in its bundle.
class AppRouterConfig {
  static List<GoRoute> getAllRoutes() => const [];
}
