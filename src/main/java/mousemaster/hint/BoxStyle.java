package mousemaster.hint;

import mousemaster.style.Color;
import mousemaster.style.GradientColor;
import mousemaster.style.Shadow;

public record BoxStyle(GradientColor color, double opacity, double borderThickness,
                       double borderLength, Color borderColor, double borderOpacity,
                       double borderRadius, double horizontalPadding, double verticalPadding,
                       Shadow shadow) {

    public static class BoxStyleBuilder {

        private GradientColor color;
        private Double opacity;
        private Double borderThickness;
        private Double borderLength;
        private Color borderColor;
        private Double borderOpacity;
        private Double borderRadius;
        private Double horizontalPadding;
        private Double verticalPadding;
        private Shadow.ShadowBuilder shadow = new Shadow.ShadowBuilder();

        public BoxStyleBuilder() {
        }

        public BoxStyleBuilder(BoxStyle boxStyle) {
            this.color = boxStyle.color;
            this.opacity = boxStyle.opacity;
            this.borderThickness = boxStyle.borderThickness;
            this.borderLength = boxStyle.borderLength;
            this.borderColor = boxStyle.borderColor;
            this.borderOpacity = boxStyle.borderOpacity;
            this.borderRadius = boxStyle.borderRadius;
            this.horizontalPadding = boxStyle.horizontalPadding;
            this.verticalPadding = boxStyle.verticalPadding;
            this.shadow = new Shadow.ShadowBuilder(boxStyle.shadow);
        }

        public GradientColor color() {
            return color;
        }

        public Double opacity() {
            return opacity;
        }

        public Double borderThickness() {
            return borderThickness;
        }

        public Double borderLength() {
            return borderLength;
        }

        public Color borderColor() {
            return borderColor;
        }

        public Double borderOpacity() {
            return borderOpacity;
        }

        public Double borderRadius() {
            return borderRadius;
        }

        public Double horizontalPadding() {
            return horizontalPadding;
        }

        public Double verticalPadding() {
            return verticalPadding;
        }

        public Shadow.ShadowBuilder shadow() {
            return shadow;
        }

        public BoxStyleBuilder color(GradientColor color) {
            this.color = color;
            return this;
        }

        public BoxStyleBuilder opacity(Double opacity) {
            this.opacity = opacity;
            return this;
        }

        public BoxStyleBuilder borderThickness(Double borderThickness) {
            this.borderThickness = borderThickness;
            return this;
        }

        public BoxStyleBuilder borderLength(Double borderLength) {
            this.borderLength = borderLength;
            return this;
        }

        public BoxStyleBuilder borderColor(Color borderColor) {
            this.borderColor = borderColor;
            return this;
        }

        public BoxStyleBuilder borderOpacity(Double borderOpacity) {
            this.borderOpacity = borderOpacity;
            return this;
        }

        public BoxStyleBuilder borderRadius(Double borderRadius) {
            this.borderRadius = borderRadius;
            return this;
        }

        public BoxStyleBuilder horizontalPadding(Double horizontalPadding) {
            this.horizontalPadding = horizontalPadding;
            return this;
        }

        public BoxStyleBuilder verticalPadding(Double verticalPadding) {
            this.verticalPadding = verticalPadding;
            return this;
        }

        public void extend(BoxStyleBuilder defaultBox) {
            if (color == null) color = defaultBox.color;
            if (opacity == null) opacity = defaultBox.opacity;
            if (borderThickness == null) borderThickness = defaultBox.borderThickness;
            if (borderLength == null) borderLength = defaultBox.borderLength;
            if (borderColor == null) borderColor = defaultBox.borderColor;
            if (borderOpacity == null) borderOpacity = defaultBox.borderOpacity;
            if (borderRadius == null) borderRadius = defaultBox.borderRadius;
            if (horizontalPadding == null) horizontalPadding = defaultBox.horizontalPadding;
            if (verticalPadding == null) verticalPadding = defaultBox.verticalPadding;
            shadow.extend(defaultBox.shadow);
        }

        public BoxStyle build() {
            return new BoxStyle(color, opacity, borderThickness, borderLength, borderColor,
                    borderOpacity, borderRadius, horizontalPadding, verticalPadding,
                    shadow.build());
        }

    }

}
