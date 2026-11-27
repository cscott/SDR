package net.cscott.sdr.webapp.client;

import java.util.ArrayList;
import java.util.List;

import com.google.gwt.canvas.client.Canvas;
import com.google.gwt.canvas.dom.client.Context2d;
import com.google.gwt.user.client.ui.AbsolutePanel;
import com.google.gwt.user.client.ui.Grid;

public class DanceFloor extends AbsolutePanel {
    public final int dancerSize = 40; /* pixels */
    private int width, height;

    private List<CompositeDancer> dancers = new ArrayList<CompositeDancer>(8);
    /** The handholds, under the dancers; null if canvas isn't supported. */
    private final Canvas handCanvas = Canvas.createIfSupported();
    /** The positions and handholds last drawn, to redraw on a resize. */
    private Position[] handPos = new Position[0];
    private int[][] hands = new int[0][];
    public DanceFloor() {
        addStyleName("dance-floor");
        if (handCanvas != null)
            this.add(handCanvas, 0, 0);
    }
    void updateCenter() {
        int oldWidth = width, oldHeight = height;
        this.width = getOffsetWidth();
        this.height = getOffsetHeight();
        if (width!=oldWidth || height!=oldHeight) {
            for (CompositeDancer d: dancers)
                updatePosition(d);
            if (handCanvas != null) {
                handCanvas.setPixelSize(width, height);
                handCanvas.setCoordinateSpaceWidth(width);
                handCanvas.setCoordinateSpaceHeight(height);
                updateHandholds(handPos, hands);
            }
        }
    }

    void setNumDancers(int n) {
        while (dancers.size() < n) {
            int i = dancers.size();
            CompositeDancer d = new CompositeDancer(i/2, (i%2)==0);
            dancers.add(d);
            this.add(d, 0, 0);
        }
        while (dancers.size() > n) {
            dancers.remove(dancers.size()-1).removeFromParent();
        }
    }
    void update(int dancerNum, Position pos) {
        update(dancerNum, pos.x, pos.y, pos.rot);
    }
    void update(int dancerNum, double x, double y, double rotation) {
        // adjust x and y to dance floor coordinates, where
        // 2 units == 1 dancer size
        CompositeDancer d = dancers.get(dancerNum);
        d.update(rotation);
        d.x = x;
        d.y = y;
        updatePosition(d);
    }
    /** Draw the handholds: for each dancer, {left, right}, as
     *  {@link EngineResults#getHandholds} returns them.  A line from
     *  center to center (once from each end), or for
     *  {@link EngineResults#SOME_DANCER} half of one, out 1 unit on that
     *  side; with a dot where the hands meet. */
    void updateHandholds(Position[] pos, int[][] hands) {
        this.handPos = pos;
        this.hands = hands;
        if (handCanvas == null) return;
        Context2d c = handCanvas.getContext2d();
        c.clearRect(0, 0, width, height);
        c.setStrokeStyle("black");
        c.setFillStyle("black");
        c.setLineWidth(2);
        for (int i=0; i<pos.length; i++) {
            Position p = pos[i];
            for (int side=0; side<2; side++) {
                int h = hands[i][side];
                double qx, qy, mx, my;
                if (h == EngineResults.SOME_DANCER) {
                    // facing is (sin rot, cos rot); left is a quarter left
                    double s = (side==0) ? -1 : 1;
                    qx = mx = p.x + s*Math.cos(p.rot);
                    qy = my = p.y - s*Math.sin(p.rot);
                } else if (h >= 0 && h < pos.length) {
                    qx = pos[h].x; qy = pos[h].y;
                    mx = (p.x + qx)/2; my = (p.y + qy)/2;
                } else continue; // NO_DANCER
                c.beginPath();
                c.moveTo(floorX(p.x), floorY(p.y));
                c.lineTo(floorX(qx), floorY(qy));
                c.stroke();
                c.beginPath();
                c.arc(floorX(mx), floorY(my), 3, 0, 2*Math.PI);
                c.fill();
            }
        }
    }
    /** Pixel coordinates of a dance floor point. */
    private double floorX(double x) { return (this.width + x*dancerSize)/2.; }
    private double floorY(double y) { return (this.height - y*dancerSize)/2.; }
    private void updatePosition(CompositeDancer d) {
        double cx = floorX(d.x);
        double cy = floorY(d.y);
        double offset = d.getSize()/2.;
        setWidgetPosition(d, (int)Math.round(cx-offset),
                          (int)Math.round(cy-offset));
    }

    static class CompositeDancer extends AbsolutePanel {
        /** The background image. */
        final Dancer dancer;
        /** The dancer number, as text.  Must be a table element because
         * only td has a functional vertical-align property.
         */
        final Grid label = new Grid(1,1);
        /** Couple # */
        final int coupleNum;
        /** Is this a boy? */
        final boolean isBoy;
        /** Position in dance floor coordinates (not pixels) */
        double x, y;
        CompositeDancer(int coupleNum, boolean isBoy) {
            Canvas c = Canvas.createIfSupported();
            dancer = (c!=null) ? new DancerCanvas(c) : new DancerSimple();
            this.coupleNum = coupleNum;
            this.isBoy = isBoy;
            // first the image
            this.add(dancer.widget(), 0, 0);
            // then the label
            this.add(label, 0, 0);
            label.setHTML(0, 0, Integer.toString(coupleNum+1));
            label.addStyleName("dancer-number");
            this.addStyleName("dancer");
            this.setPixelSize(getSize(), getSize());
        }
        void update(double rotation) {
            this.dancer.drawDancer(coupleNum, isBoy, rotation);
        }
        int getSize() { return this.dancer.getSize(); }
    }
}
