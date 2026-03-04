import 'package:flutter/material.dart';
import 'package:provider/provider.dart';
import '../providers/theme_provider.dart';

class SettingsScreen extends StatelessWidget {
  const SettingsScreen({super.key});

  @override
  Widget build(BuildContext context) {
    return Scaffold(
      appBar: AppBar(
        title: const Text(
          'Settings',
          style: TextStyle(fontWeight: FontWeight.bold),
        ),
        elevation: 0,
        // Use the theme background instead of hardcoded Colors.black
        backgroundColor: Theme.of(context).scaffoldBackgroundColor,
      ),
      body: Consumer<ThemeProvider>(
        builder: (context, themeProvider, _) {
          final isDark = themeProvider.isDarkMode;
          return ListView(
            padding: const EdgeInsets.all(16.0),
            children: [
              _buildSectionHeader(context, 'Appearance'),
              SwitchListTile(
                title: const Text(
                  'Dark Mode',
                  style: TextStyle(fontWeight: FontWeight.bold),
                ),
                subtitle: const Text('Toggle between dark and light themes'),
                value: isDark,
                activeTrackColor: Theme.of(
                  context,
                ).primaryColor.withValues(alpha: 0.5),
                activeThumbColor: Theme.of(context).primaryColor,
                onChanged: (value) => themeProvider.toggleTheme(value),
                secondary: Icon(isDark ? Icons.dark_mode : Icons.light_mode),
              ),
              const Divider(height: 32),
              const Padding(
                padding: EdgeInsets.symmetric(vertical: 8.0),
                child: Text(
                  'Other controls like Sleep Timer and Alarm are now available directly in the profile menu on the Home screen for your convenience.',
                  style: TextStyle(color: Colors.grey, fontSize: 13),
                ),
              ),
            ],
          );
        },
      ),
    );
  }

  Widget _buildSectionHeader(BuildContext context, String title) {
    return Padding(
      padding: const EdgeInsets.symmetric(vertical: 8.0),
      child: Text(
        title,
        style: TextStyle(
          color: Theme.of(context).primaryColor,
          fontSize: 14,
          fontWeight: FontWeight.bold,
          letterSpacing: 1.2,
        ),
      ),
    );
  }
}
