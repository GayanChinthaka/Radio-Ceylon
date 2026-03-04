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
        title: Text(
          'Edit Channels',
          style: TextStyle(fontWeight: FontWeight.bold),
        ),
        backgroundColor: Theme.of(context).scaffoldBackgroundColor,
        elevation: 0,
        actions: [
          IconButton(
            icon: Icon(Icons.restore),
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
                "No channels available.",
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
                      ? Icon(Icons.radio, color: Colors.white)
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
                  style: TextStyle(color: Colors.grey),
                  maxLines: 1,
                  overflow: TextOverflow.ellipsis,
                ),
                trailing: Row(
                  mainAxisSize: MainAxisSize.min,
                  children: [
                    IconButton(
                      icon: Icon(Icons.edit, color: Colors.blueAccent),
                      onPressed: () =>
                          _showAddEditChannelDialog(context, channel: channel),
                    ),
                    IconButton(
                      icon: Icon(Icons.delete, color: Colors.redAccent),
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
        child: Icon(Icons.add, color: Colors.black),
        onPressed: () => _showAddEditChannelDialog(context),
      ),
    );
  }

  void _confirmRestoreDefaults(BuildContext context) {
    showDialog(
      context: context,
      builder: (context) {
        return AlertDialog(
          backgroundColor: Colors.grey[900],
          title: Text(
            'Restore Defaults?',
            style: TextStyle(color: Colors.white),
          ),
          content: Text(
            'This will remove all custom channels and revert edits to original channels.',
            style: TextStyle(color: Colors.white70),
          ),
          actions: [
            TextButton(
              onPressed: () => Navigator.pop(context),
              child: Text('Cancel', style: TextStyle(color: Colors.grey)),
            ),
            TextButton(
              onPressed: () {
                Provider.of<ChannelProvider>(
                  context,
                  listen: false,
                ).restoreDefaults();
                Navigator.pop(context);
              },
              child: Text('Restore', style: TextStyle(color: Colors.redAccent)),
            ),
          ],
        );
      },
    );
  }

  void _showAddEditChannelDialog(BuildContext context, {Channel? channel}) {
    final nameController = TextEditingController(text: channel?.name);
    final urlController = TextEditingController(text: channel?.url);
    final logoController = TextEditingController(text: channel?.logo);
    final isEditing = channel != null;

    showDialog(
      context: context,
      builder: (context) {
        return AlertDialog(
          backgroundColor: Theme.of(context).cardColor,
          title: Text(
            isEditing ? 'Edit Channel' : 'Add Channel',
            style: TextStyle(
              color: Theme.of(context).textTheme.bodyLarge?.color,
            ),
          ),
          content: SingleChildScrollView(
            child: Column(
              mainAxisSize: MainAxisSize.min,
              children: [
                TextField(
                  controller: nameController,
                  style: TextStyle(
                    color: Theme.of(context).textTheme.bodyLarge?.color,
                  ),
                  decoration: InputDecoration(
                    labelText: 'Name',
                    labelStyle: TextStyle(color: Colors.grey),
                    enabledBorder: UnderlineInputBorder(
                      borderSide: BorderSide(color: Colors.grey),
                    ),
                  ),
                ),
                TextField(
                  controller: urlController,
                  style: TextStyle(color: Colors.white),
                  decoration: InputDecoration(
                    labelText: 'Stream URL',
                    labelStyle: TextStyle(color: Colors.grey),
                    enabledBorder: UnderlineInputBorder(
                      borderSide: BorderSide(color: Colors.grey),
                    ),
                  ),
                ),
                TextField(
                  controller: logoController,
                  style: TextStyle(color: Colors.white),
                  decoration: InputDecoration(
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
              child: Text('Cancel', style: TextStyle(color: Colors.grey)),
            ),
            TextButton(
              onPressed: () {
                if (nameController.text.isNotEmpty &&
                    urlController.text.isNotEmpty) {
                  final provider = Provider.of<ChannelProvider>(
                    context,
                    listen: false,
                  );
                  if (isEditing) {
                    provider.editChannel(
                      channel.id,
                      nameController.text,
                      urlController.text,
                      logoController.text.isEmpty ? null : logoController.text,
                    );
                  } else {
                    provider.addChannel(
                      nameController.text,
                      urlController.text,
                      logoController.text.isEmpty ? null : logoController.text,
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
      },
    );
  }
}
