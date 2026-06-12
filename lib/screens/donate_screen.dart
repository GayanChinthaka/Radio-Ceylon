import 'package:flutter/material.dart';
import 'package:flutter/services.dart';
import 'package:url_launcher/url_launcher.dart';

class DonateScreen extends StatelessWidget {
  const DonateScreen({super.key});

  static const _solAddress = 'EjfrikoyhXGxxDeYbZpPk3YEzyjfJADfoz8gZEKenXpp';
  static const _usdtAddress = '0x69380b3518a5fda238a51ebd6752c5f1bd24f1ea';

  Future<void> _launchCoffee() async {
    final Uri url = Uri.parse('https://www.buymeacoffee.com/gayanchinthaka');
    if (!await launchUrl(url, mode: LaunchMode.externalApplication)) {
      throw Exception('Could not launch $url');
    }
  }

  void _copyAddress(BuildContext context, String address, String coin) {
    Clipboard.setData(ClipboardData(text: address));
    ScaffoldMessenger.of(context)
      ..clearSnackBars()
      ..showSnackBar(
        SnackBar(
          content: Row(
            children: [
              Icon(Icons.check_circle_rounded,
                  color: Theme.of(context).primaryColor, size: 18),
              const SizedBox(width: 10),
              Text(
                '$coin address copied',
                style: const TextStyle(fontWeight: FontWeight.w600, fontSize: 14),
              ),
            ],
          ),
          behavior: SnackBarBehavior.floating,
          duration: const Duration(seconds: 2),
          shape: RoundedRectangleBorder(borderRadius: BorderRadius.circular(12)),
          margin: const EdgeInsets.all(16),
        ),
      );
  }

  void _showQrFullscreen(BuildContext context, String assetPath) {
    showDialog(
      context: context,
      builder: (_) => GestureDetector(
        onTap: () => Navigator.pop(context),
        child: Dialog(
          backgroundColor: Colors.transparent,
          insetPadding: const EdgeInsets.all(24),
          child: Column(
            mainAxisSize: MainAxisSize.min,
            children: [
              Container(
                decoration: BoxDecoration(
                  color: Colors.white,
                  borderRadius: BorderRadius.circular(20),
                ),
                padding: const EdgeInsets.all(20),
                child: ClipRRect(
                  borderRadius: BorderRadius.circular(12),
                  child: Image.asset(assetPath),
                ),
              ),
              const SizedBox(height: 12),
              const Text(
                'Tap anywhere to close',
                style: TextStyle(color: Colors.white70, fontSize: 13),
              ),
            ],
          ),
        ),
      ),
    );
  }

  @override
  Widget build(BuildContext context) {
    const solColor = Color(0xFF9945FF);
    const usdtColor = Color(0xFF26A17B);

    return Scaffold(
      appBar: AppBar(
        title: const Text(
          'Support Development',
          style: TextStyle(fontWeight: FontWeight.bold),
        ),
        elevation: 0,
        backgroundColor: Theme.of(context).scaffoldBackgroundColor,
      ),
      body: SingleChildScrollView(
        padding: const EdgeInsets.symmetric(horizontal: 24, vertical: 16),
        child: Column(
          crossAxisAlignment: CrossAxisAlignment.center,
          children: [
            const SizedBox(height: 8),
            Text(
              'Every contribution helps keep this app free and maintained. Thank you!',
              textAlign: TextAlign.center,
              style: TextStyle(
                color: Theme.of(context).disabledColor,
                fontSize: 14,
                height: 1.5,
              ),
            ),
            const SizedBox(height: 28),

            // SOL
            _CryptoCard(
              coin: 'SOL',
              network: 'Solana',
              address: _solAddress,
              coinColor: solColor,
              qrAsset: 'assets/wallets/SOL.jpeg',
              onCopy: () => _copyAddress(context, _solAddress, 'SOL'),
              onQrTap: () =>
                  _showQrFullscreen(context, 'assets/wallets/SOL.jpeg'),
            ),
            const SizedBox(height: 12),

            // USDT
            _CryptoCard(
              coin: 'USDT',
              network: 'BNB Smart Chain (BEP20)',
              address: _usdtAddress,
              coinColor: usdtColor,
              qrAsset: 'assets/wallets/USDT.jpeg',
              onCopy: () => _copyAddress(context, _usdtAddress, 'USDT'),
              onQrTap: () =>
                  _showQrFullscreen(context, 'assets/wallets/USDT.jpeg'),
            ),
            const SizedBox(height: 28),

            Row(
              children: [
                Expanded(
                    child: Divider(
                        color: Theme.of(context)
                            .dividerColor
                            .withValues(alpha: 0.4))),
                const Padding(
                  padding: EdgeInsets.symmetric(horizontal: 12),
                  child: Text('or', style: TextStyle(fontSize: 13)),
                ),
                Expanded(
                    child: Divider(
                        color: Theme.of(context)
                            .dividerColor
                            .withValues(alpha: 0.4))),
              ],
            ),
            const SizedBox(height: 20),

            // Buy me a coffee
            ElevatedButton.icon(
              onPressed: _launchCoffee,
              icon: const Icon(Icons.coffee, color: Colors.black),
              label: const Text(
                'Buy me a coffee',
                style: TextStyle(
                  color: Colors.black,
                  fontSize: 16,
                  fontWeight: FontWeight.bold,
                ),
              ),
              style: ElevatedButton.styleFrom(
                backgroundColor: Colors.amber,
                minimumSize: const Size(double.infinity, 54),
                shape: RoundedRectangleBorder(
                  borderRadius: BorderRadius.circular(30),
                ),
                elevation: 4,
              ),
            ),
            const SizedBox(height: 40),
          ],
        ),
      ),
    );
  }
}

class _CryptoCard extends StatelessWidget {
  final String coin;
  final String network;
  final String address;
  final Color coinColor;
  final String qrAsset;
  final VoidCallback onCopy;
  final VoidCallback onQrTap;

  const _CryptoCard({
    required this.coin,
    required this.network,
    required this.address,
    required this.coinColor,
    required this.qrAsset,
    required this.onCopy,
    required this.onQrTap,
  });

  @override
  Widget build(BuildContext context) {
    final primaryColor = Theme.of(context).primaryColor;

    return Container(
      decoration: BoxDecoration(
        color: Theme.of(context).cardColor,
        borderRadius: BorderRadius.circular(14),
        border: Border.all(
            color: primaryColor.withValues(alpha: 0.3), width: 1),
      ),
      padding: const EdgeInsets.all(12),
      child: Row(
        crossAxisAlignment: CrossAxisAlignment.center,
        children: [
          GestureDetector(
            onTap: onQrTap,
            child: Container(
              width: 80,
              height: 80,
              decoration: BoxDecoration(
                borderRadius: BorderRadius.circular(10),
                border: Border.all(
                    color: primaryColor.withValues(alpha: 0.35), width: 1),
              ),
              child: ClipRRect(
                borderRadius: BorderRadius.circular(9),
                child: Image.asset(
                  qrAsset,
                  width: 80,
                  height: 80,
                  fit: BoxFit.cover,
                  alignment: Alignment.center,
                ),
              ),
            ),
          ),
          const SizedBox(width: 14),
          Expanded(
            child: Column(
              crossAxisAlignment: CrossAxisAlignment.start,
              children: [
                Row(
                  children: [
                    Container(
                      padding: const EdgeInsets.symmetric(
                          horizontal: 8, vertical: 3),
                      decoration: BoxDecoration(
                        color: coinColor.withValues(alpha: 0.15),
                        borderRadius: BorderRadius.circular(6),
                      ),
                      child: Text(
                        coin,
                        style: TextStyle(
                          color: coinColor,
                          fontWeight: FontWeight.bold,
                          fontSize: 12,
                        ),
                      ),
                    ),
                    const SizedBox(width: 8),
                    Expanded(
                      child: Text(
                        network,
                        style: TextStyle(
                            color: Theme.of(context).disabledColor,
                            fontSize: 11),
                        overflow: TextOverflow.ellipsis,
                      ),
                    ),
                  ],
                ),
                const SizedBox(height: 8),
                Text(
                  address,
                  style: TextStyle(
                    color:
                        Theme.of(context).textTheme.bodyMedium?.color,
                    fontSize: 10,
                    fontFamily: 'monospace',
                    height: 1.45,
                  ),
                ),
                const SizedBox(height: 8),
                GestureDetector(
                  onTap: onCopy,
                  child: Container(
                    padding: const EdgeInsets.symmetric(
                        horizontal: 10, vertical: 5),
                    decoration: BoxDecoration(
                      color: primaryColor.withValues(alpha: 0.08),
                      borderRadius: BorderRadius.circular(8),
                      border: Border.all(
                          color: primaryColor.withValues(alpha: 0.5),
                          width: 1),
                    ),
                    child: Row(
                      mainAxisSize: MainAxisSize.min,
                      children: [
                        Icon(Icons.copy_rounded,
                            color: primaryColor, size: 12),
                        const SizedBox(width: 5),
                        Text(
                          'Copy address',
                          style: TextStyle(
                            color: primaryColor,
                            fontSize: 11,
                            fontWeight: FontWeight.w600,
                          ),
                        ),
                      ],
                    ),
                  ),
                ),
              ],
            ),
          ),
        ],
      ),
    );
  }
}
