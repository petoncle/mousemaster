package mousemaster.qt;

import io.qt.gui.QColor;
import io.qt.gui.QPainter;
import io.qt.gui.QPixmap;
import mousemaster.screen.Offset;
import mousemaster.screen.Rectangle;

import java.util.ArrayList;
import java.util.List;

/**
 * A rectangle of a TransparentWindow that paints itself, then its children in z order. Its
 * position is in the coordinates of its parent. It is hidden until it is shown.
 */
public class PaintedArea {

    private PaintedArea parent;
    private final List<PaintedArea> children = new ArrayList<>();
    Rectangle geometry = new Rectangle(0, 0, 0, 0);
    private boolean hidden = true;
    Offset childrenOffset = new Offset(0, 0);

    public PaintedArea(PaintedArea parent) {
        setParent(parent);
    }

    /** Paints dirty, in the coordinates of the area. The painter clips to it. */
    protected void paint(QPainter painter, Rectangle dirty) {
    }

    protected void paintChildren(QPainter painter, Rectangle dirty) {
        for (PaintedArea child : children) {
            if (child.hidden)
                continue;
            int childX = childrenOffset.x() + child.x();
            int childY = childrenOffset.y() + child.y();
            Rectangle childDirty = dirty.intersection(
                    new Rectangle(childX, childY, child.width(), child.height()));
            if (childDirty.isEmpty())
                continue;
            painter.save();
            painter.translate(childX, childY);
            child.paintWithChildren(painter, new Rectangle(childDirty.x() - childX,
                    childDirty.y() - childY, childDirty.width(), childDirty.height()));
            painter.restore();
        }
    }

    final void paintWithChildren(QPainter painter, Rectangle dirty) {
        painter.save();
        painter.setClipRect(dirty.x(), dirty.y(), dirty.width(), dirty.height());
        paint(painter, dirty);
        painter.restore();
        paintChildren(painter, dirty);
    }

    public final QPixmap grab(Rectangle grabbed) {
        double devicePixelRatio = devicePixelRatio();
        QPixmap pixmap = new QPixmap((int) Math.round(grabbed.width() * devicePixelRatio),
                (int) Math.round(grabbed.height() * devicePixelRatio));
        pixmap.setDevicePixelRatio(devicePixelRatio);
        QColor transparent = new QColor(0, 0, 0, 0);
        pixmap.fill(transparent);
        transparent.dispose();
        QPainter painter = new QPainter(pixmap);
        painter.translate(-grabbed.x(), -grabbed.y());
        paintWithChildren(painter, grabbed.intersection(bounds()));
        painter.end();
        painter.dispose();
        return pixmap;
    }

    public TransparentWindow window() {
        return parent.window();
    }

    public double devicePixelRatio() {
        return window().devicePixelRatio();
    }

    public final List<PaintedArea> children() {
        return List.copyOf(children);
    }

    /** Above the other children of the parent. A null parent detaches the area. */
    public final void setParent(PaintedArea parent) {
        update();
        if (this.parent != null)
            this.parent.children.remove(this);
        this.parent = parent;
        if (parent != null)
            parent.children.add(this);
        update();
    }

    public final void raise() {
        setParent(parent);
    }

    public final void show() {
        setVisible(true);
    }

    public final void hide() {
        setVisible(false);
    }

    public void setVisible(boolean visible) {
        if (visible != hidden)
            return;
        update();
        hidden = !visible;
        update();
    }

    public final boolean isHidden() {
        return hidden;
    }

    public final int x() {
        return geometry.x();
    }

    public final int y() {
        return geometry.y();
    }

    public final int width() {
        return geometry.width();
    }

    public final int height() {
        return geometry.height();
    }

    public final Rectangle geometry() {
        return geometry;
    }

    /** The whole area, in its own coordinates. */
    public final Rectangle bounds() {
        return new Rectangle(0, 0, width(), height());
    }

    public void setGeometry(int x, int y, int width, int height) {
        update();
        geometry = new Rectangle(x, y, width, height);
        update();
    }

    public void setChildrenOffset(Offset childrenOffset) {
        children.forEach(PaintedArea::update);
        this.childrenOffset = childrenOffset;
        children.forEach(PaintedArea::update);
    }

    public final void update() {
        update(bounds());
    }

    /** Has dirty, in the coordinates of the area, painted at the next paint of the window. */
    public void update(Rectangle dirty) {
        if (hidden || parent == null)
            return;
        Rectangle visible = dirty.intersection(bounds());
        if (!visible.isEmpty())
            parent.update(new Rectangle(parent.childrenOffset.x() + x() + visible.x(),
                    parent.childrenOffset.y() + y() + visible.y(), visible.width(),
                    visible.height()));
    }

}
