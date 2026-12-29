package mousemaster.register;

import mousemaster.pattern.MatchCase;

public record Sort(SortKey key, MatchCase matchCase, boolean unique, SortOrder order) {

    public static class SortBuilder {

        private SortKey key;
        private MatchCase matchCase;
        private Boolean unique;
        private SortOrder order;

        public SortBuilder key(SortKey key) {
            this.key = key;
            return this;
        }

        public SortBuilder matchCase(MatchCase matchCase) {
            this.matchCase = matchCase;
            return this;
        }

        public SortBuilder unique(Boolean unique) {
            this.unique = unique;
            return this;
        }

        public SortBuilder order(SortOrder order) {
            this.order = order;
            return this;
        }

        public void extend(SortBuilder parent) {
            if (key == null) key = parent.key;
            if (matchCase == null) matchCase = parent.matchCase;
            if (unique == null) unique = parent.unique;
            if (order == null) order = parent.order;
        }

        public Sort build() {
            return new Sort(key, matchCase, unique, order);
        }

    }

}
