import 'package:flutter/material.dart';
import 'package:provider/provider.dart';
import 'package:cached_network_image/cached_network_image.dart';
import '../providers/channel_provider.dart';
import '../models/channel.dart';

class EditChannelsScreen extends StatelessWidget {
  const EditChannelsScreen({super.key});

  @override
  Widget build(BuildContext context) {
    return Scaffold(
      backgroundColor: Theme.of(context).scaffoldBackgroundColor,
      appBar: AppBar(
        title: const Text(
          'Edit Channels',
          style: TextStyle(fontWeight: FontWeight.bold),
        ),
        backgroundColor: Theme.of(context).scaffoldBackgroundColor,
        elevation: 0,
        actions: [
          IconButton(
            icon: const Icon(Icons.restore),
            tooltip: 'Restore Defaults',
            onPressed: () => _confirmRestoreDefaults(context),
          ),
        ],
      ),
      body: Consumer<ChannelProvider>(
        builder: (context, provider, child) {
          final channels = provider.channels;

          if (channels.isEmpty) {
            return Center(
              child: Text(
                'No channels available.',
                style: TextStyle(color: Theme.of(context).disabledColor),
              ),
            );
          }

          return ListView.builder(
            itemCount: channels.length,
            itemBuilder: (context, index) {
              final channel = channels[index];
              return ListTile(
                leading: CircleAvatar(
                  backgroundColor: Colors.grey[800],
                  backgroundImage: channel.logo != null
                      ? CachedNetworkImageProvider(channel.logo!)
                      : null,
                  child: channel.logo == null
                      ? const Icon(Icons.radio, color: Colors.white)
                      : null,
                ),
                title: Text(
                  channel.name,
                  style: TextStyle(
                    color: Theme.of(context).textTheme.bodyLarge?.color,
                  ),
                ),
                subtitle: Text(
                  channel.url,
                  style: const TextStyle(color: Colors.grey),
                  maxLines: 1,
                  overflow: TextOverflow.ellipsis,
                ),
                trailing: Row(
                  mainAxisSize: MainAxisSize.min,
                  children: [
                    IconButton(
                      icon: const Icon(Icons.edit, color: Colors.blueAccent),
                      onPressed: () =>
                          _showAddEditChannelDialog(context, channel: channel),
                    ),
                    IconButton(
                      icon: const Icon(Icons.delete, color: Colors.redAccent),
                      onPressed: () => provider.removeChannel(channel.id),
                    ),
                  ],
                ),
              );
            },
          );
        },
      ),
      floatingActionButton: FloatingActionButton(
        backgroundColor: Theme.of(context).primaryColor,
        onPressed: () => _showAddEditChannelDialog(context),
        child: const Icon(Icons.add, color: Colors.black),
      ),
    );
  }

  void _confirmRestoreDefaults(BuildContext context) {
    showDialog(
      context: context,
      builder: (context) {
        return AlertDialog(
          backgroundColor: Colors.grey[900],
          title: const Text(
            'Restore Defaults?',
            style: TextStyle(color: Colors.white),
          ),
          content: const Text(
            'This will remove all custom channels and revert edits to original channels.',
            style: TextStyle(color: Colors.white70),
          ),
          actions: [
            TextButton(
              onPressed: () => Navigator.pop(context),
              child: const Text('Cancel', style: TextStyle(color: Colors.grey)),
            ),
            TextButton(
              onPressed: () {
                Provider.of<ChannelProvider>(
                  context,
                  listen: false,
                ).restoreDefaults();
                Navigator.pop(context);
              },
              child: const Text(
                'Restore',
                style: TextStyle(color: Colors.redAccent),
              ),
            ),
          ],
        );
      },
    );
  }

  void _showAddEditChannelDialog(BuildContext context, {Channel? channel}) {
    showDialog(
      context: context,
      builder: (context) => _AddEditChannelDialog(channel: channel),
    );
  }
}

// ---------------------------------------------------------------------------
// Add / Edit Channel Dialog – owns its TextEditingControllers
// ---------------------------------------------------------------------------

class _AddEditChannelDialog extends StatefulWidget {
  final Channel? channel;

  const _AddEditChannelDialog({this.channel});

  @override
  State<_AddEditChannelDialog> createState() => _AddEditChannelDialogState();
}

class _AddEditChannelDialogState extends State<_AddEditChannelDialog> {
  late final TextEditingController _nameController;
  late final TextEditingController _urlController;
  late final TextEditingController _logoController;

  @override
  void initState() {
    super.initState();
    _nameController = TextEditingController(text: widget.channel?.name);
    _urlController = TextEditingController(text: widget.channel?.url);
    _logoController = TextEditingController(text: widget.channel?.logo);
  }

  @override
  void dispose() {
    _nameController.dispose();
    _urlController.dispose();
    _logoController.dispose();
    super.dispose();
  }

  @override
  Widget build(BuildContext context) {
    final isEditing = widget.channel != null;
    final textColor = Theme.of(context).textTheme.bodyLarge?.color;

    return AlertDialog(
      backgroundColor: Theme.of(context).cardColor,
      title: Text(
        isEditing ? 'Edit Channel' : 'Add Channel',
        style: TextStyle(color: textColor),
      ),
      content: SingleChildScrollView(
        child: Column(
          mainAxisSize: MainAxisSize.min,
          children: [
            TextField(
              controller: _nameController,
              style: TextStyle(color: textColor),
              decoration: const InputDecoration(
                labelText: 'Name',
                labelStyle: TextStyle(color: Colors.grey),
                enabledBorder: UnderlineInputBorder(
                  borderSide: BorderSide(color: Colors.grey),
                ),
              ),
            ),
            TextField(
              controller: _urlController,
              style: const TextStyle(color: Colors.white),
              decoration: const InputDecoration(
                labelText: 'Stream URL',
                labelStyle: TextStyle(color: Colors.grey),
                enabledBorder: UnderlineInputBorder(
                  borderSide: BorderSide(color: Colors.grey),
                ),
              ),
            ),
            TextField(
              controller: _logoController,
              style: const TextStyle(color: Colors.white),
              decoration: const InputDecoration(
                labelText: 'Logo URL (Optional)',
                labelStyle: TextStyle(color: Colors.grey),
                enabledBorder: UnderlineInputBorder(
                  borderSide: BorderSide(color: Colors.grey),
                ),
              ),
            ),
          ],
        ),
      ),
      actions: [
        TextButton(
          onPressed: () => Navigator.pop(context),
          child: const Text('Cancel', style: TextStyle(color: Colors.grey)),
        ),
        TextButton(
          onPressed: () {
            if (_nameController.text.isNotEmpty &&
                _urlController.text.isNotEmpty) {
              final provider = Provider.of<ChannelProvider>(
                context,
                listen: false,
              );
              final logoText = _logoController.text.trim();
              if (isEditing) {
                provider.editChannel(
                  widget.channel!.id,
                  _nameController.text,
                  _urlController.text,
                  logoText.isEmpty ? null : logoText,
                );
              } else {
                provider.addChannel(
                  _nameController.text,
                  _urlController.text,
                  logoText.isEmpty ? null : logoText,
                );
              }
              Navigator.pop(context);
            }
          },
          child: Text(
            'Save',
            style: TextStyle(color: Theme.of(context).primaryColor),
          ),
        ),
      ],
    );
  }
}
