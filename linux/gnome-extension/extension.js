import Gio from 'gi://Gio';
import GLib from 'gi://GLib';
import Meta from 'gi://Meta';
import * as Main from 'resource:///org/gnome/shell/ui/main.js';
import {getInputSourceManager} from 'resource:///org/gnome/shell/ui/status/keyboard.js';

const appWindowTypes = [
    Meta.WindowType.NORMAL, Meta.WindowType.DIALOG, Meta.WindowType.MODAL_DIALOG,
    Meta.WindowType.UTILITY,
];

export default class {
    enable() {
        this.dbusObject = Gio.DBusExportedObject.wrapJSObject(`
            <node>
                <interface name="mousemaster.GnomeExtension">
                    <method name="windows">
                        <arg type="d" direction="out"/>
                        <arg type="aav" direction="out"/>
                    </method>
                    <method name="mousePosition">
                        <arg type="d" direction="out"/>
                        <arg type="d" direction="out"/>
                    </method>
                    <method name="keyboardLayout">
                        <arg type="s" direction="out"/>
                    </method>
                    <signal name="windowsChanged">
                        <arg type="d"/>
                        <arg type="aav"/>
                    </signal>
                    <signal name="keyboardLayoutChanged">
                        <arg type="s"/>
                    </signal>
                </interface>
            </node>`, this);
        this.dbusObject.export(Gio.DBus.session, '/mousemaster');
        global.display.connectObject('window-created', (_, window) => this.watch(window),
            'restacked', this.sendWindowsSoon, 'notify::focus-window', this.sendWindowsSoon, this);
        global.workspace_manager.connectObject('active-workspace-changed', this.sendWindowsSoon,
            this);
        Main.layoutManager.connectObject('monitors-changed', this.sendWindowsSoon, this);
        getInputSourceManager().connectObject('current-source-changed', this.sendKeyboardLayout,
            this);
        this.sendKeyboardLayout();
        for (const window of global.display.list_all_windows())
            this.watch(window);
    }

    disable() {
        if (this.timer)
            GLib.source_remove(this.timer);
        this.timer = 0;
        for (const window of global.display.list_all_windows())
            window.disconnectObject(this);
        getInputSourceManager().disconnectObject(this);
        Main.layoutManager.disconnectObject(this);
        global.workspace_manager.disconnectObject(this);
        global.display.disconnectObject(this);
        this.dbusObject.unexport();
        this.dbusObject = null;
    }

    watch(window) {
        for (const signal of ['position-changed', 'size-changed', 'workspace-changed',
            'notify::title', 'notify::minimized'])
            window.connectObject(signal, this.sendWindowsSoon, this);
        // GNOME keeps a closed window in memory until we disconnect from it.
        window.connectObject('unmanaged', () => {
            window.disconnectObject(this);
            this.sendWindowsSoon();
        }, this);
        this.sendWindowsSoon();
    }

    sendWindowsSoon = () => {
        if (this.timer)
            return;
        this.timer = GLib.timeout_add(GLib.PRIORITY_DEFAULT, 5, () => {
            this.timer = 0;
            this.dbusObject.emit_signal('windowsChanged',
                new GLib.Variant('(daav)', this.windows()));
            return GLib.SOURCE_REMOVE;
        });
    };

    windows() {
        const workspace = global.workspace_manager.get_active_workspace();
        const windows = global.display.sort_windows_by_stacking(global.display.list_all_windows())
            .filter(window => appWindowTypes.includes(window.window_type) &&
                window.showing_on_its_workspace() && window.located_on_workspace(workspace));
        return [global.stage.width, windows.map(window => this.values(window))];
    }

    /** As fractions of the width and of the height of the desktop. */
    mousePosition() {
        const [x, y] = global.get_pointer();
        return [x / global.stage.width, y / global.stage.height];
    }

    sendKeyboardLayout = () => {
        this.dbusObject.emit_signal('keyboardLayoutChanged',
            new GLib.Variant('(s)', [this.keyboardLayout()]));
    };

    /** For example fr, or fr+oss for a variant. */
    keyboardLayout() {
        const {currentSource, keyboardManager} = getInputSourceManager();
        const layout = currentSource?.xkbId;
        if (layout && layout !== 'default')
            return layout;
        // An input method can keep the layout that was active before it.
        return keyboardManager.currentLayout?.id ?? '';
    }

    values(window) {
        const rectangle = window.get_frame_rect();
        const values = [
            new GLib.Variant('s', `${window.get_id()}`), new GLib.Variant('i', window.get_pid()),
            new GLib.Variant('s', window.title ?? ''), new GLib.Variant('b', window.has_focus()),
        ];
        for (const {x, y, width, height} of [rectangle,
            window.frame_rect_to_client_rect(rectangle), window.get_buffer_rect()])
            values.push(...[x, y, width, height].map(value => new GLib.Variant('d', value)));
        return values;
    }
}
