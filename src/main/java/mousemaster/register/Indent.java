package mousemaster.register;

public record Indent(IndentCharacter character, int length) {

    public static class IndentBuilder {

        private IndentCharacter character;
        private Integer length;

        public IndentBuilder character(IndentCharacter character) {
            this.character = character;
            return this;
        }

        public IndentBuilder length(Integer length) {
            this.length = length;
            return this;
        }

        public void extend(IndentBuilder parent) {
            if (character == null) character = parent.character;
            if (length == null) length = parent.length;
        }

        public Indent build() {
            return new Indent(character, length);
        }

    }

}
