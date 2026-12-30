// The LZMA decoder of the public LZMA specification, for a whole stream in memory.
typedef struct {
    const BYTE *packed;
    DWORD range, code;
} RangeDecoder;

typedef struct {
    WORD choice, choice2, low[16][8], middle[16][8], high[256];
} LengthProbabilities;

typedef struct {
    WORD match[12][16], rep[12], repG0[12], repG1[12], repG2[12], rep0Long[12][16],
            distanceSlot[4][64], distance[115], align[16];
    LengthProbabilities length, repLength;
    WORD literal[1];
} Probabilities;

static size_t probabilitiesSize(int contextBits, int positionBits) {
    return sizeof(Probabilities) + (((size_t) 0x300 << (contextBits + positionBits)) * sizeof(WORD));
}

static __forceinline void normalize(RangeDecoder *decoder) {
    if (decoder->range < 1 << 24) {
        decoder->range <<= 8;
        decoder->code = decoder->code << 8 | *decoder->packed++;
    }
}

static __forceinline int decodeBit(RangeDecoder *decoder, WORD *probability) {
    DWORD bound = (decoder->range >> 11) * *probability;
    int bit = decoder->code >= bound;
    if (bit) {
        decoder->range -= bound;
        decoder->code -= bound;
        *probability -= *probability >> 5;
    }
    else {
        decoder->range = bound;
        *probability += (2048 - *probability) >> 5;
    }
    normalize(decoder);
    return bit;
}

static DWORD decodeTree(RangeDecoder *decoder, WORD *probabilities, int bitCount) {
    DWORD node = 1;
    for (int index = 0; index < bitCount; index++)
        node = node << 1 | decodeBit(decoder, &probabilities[node]);
    return node - (1 << bitCount);
}

static DWORD decodeReverseTree(RangeDecoder *decoder, WORD *probabilities, int bitCount) {
    DWORD node = 1, value = 0;
    for (int index = 0; index < bitCount; index++) {
        int bit = decodeBit(decoder, &probabilities[node]);
        node = node << 1 | bit;
        value |= bit << index;
    }
    return value;
}

static DWORD decodeDirectBits(RangeDecoder *decoder, int bitCount) {
    DWORD value = 0;
    for (int index = 0; index < bitCount; index++) {
        decoder->range >>= 1;
        int bit = decoder->code >= decoder->range;
        if (bit)
            decoder->code -= decoder->range;
        value = value << 1 | bit;
        normalize(decoder);
    }
    return value;
}

static DWORD decodeLength(RangeDecoder *decoder, LengthProbabilities *length, int position) {
    if (!decodeBit(decoder, &length->choice))
        return 2 + decodeTree(decoder, length->low[position], 3);
    if (!decodeBit(decoder, &length->choice2))
        return 10 + decodeTree(decoder, length->middle[position], 3);
    return 18 + decodeTree(decoder, length->high, 8);
}

static void decodeLzma(const BYTE *packed, BYTE *unpacked, size_t size, int contextBits,
                       int positionBits, int matchPositionBits, Probabilities *probabilities) {
    RangeDecoder decoder = {packed + 5, 0xFFFFFFFF, _byteswap_ulong(*(const DWORD *) (packed + 1))};
    size_t probabilityCount = probabilitiesSize(contextBits, positionBits) / sizeof(WORD);
    for (size_t index = 0; index < probabilityCount; index++)
        ((WORD *) probabilities)[index] = 1024;
    DWORD state = 0, rep0 = 0, rep1 = 0, rep2 = 0, rep3 = 0;
    for (size_t offset = 0; offset < size;) {
        int position = offset & ((1 << matchPositionBits) - 1);
        if (!decodeBit(&decoder, &probabilities->match[state][position])) {
            DWORD previous = offset ? unpacked[offset - 1] : 0, symbol = 1;
            WORD *literal = probabilities->literal + 0x300 *
                    (((offset & ((1 << positionBits) - 1)) << contextBits) +
                     (previous >> (8 - contextBits)));
            if (state >= 7) {
                DWORD matched = unpacked[offset - rep0 - 1];
                while (symbol < 0x100) {
                    DWORD matchedBit = matched >> 7 & 1;
                    matched <<= 1;
                    DWORD bit = decodeBit(&decoder, &literal[((1 + matchedBit) << 8) + symbol]);
                    symbol = symbol << 1 | bit;
                    if (matchedBit != bit)
                        break;
                }
            }
            while (symbol < 0x100)
                symbol = symbol << 1 | decodeBit(&decoder, &literal[symbol]);
            unpacked[offset++] = (BYTE) symbol;
            state = state < 4 ? 0 : state < 10 ? state - 3 : state - 6;
            continue;
        }
        DWORD length;
        if (decodeBit(&decoder, &probabilities->rep[state])) {
            if (!decodeBit(&decoder, &probabilities->repG0[state])) {
                if (!decodeBit(&decoder, &probabilities->rep0Long[state][position])) {
                    unpacked[offset] = unpacked[offset - rep0 - 1];
                    offset++;
                    state = state < 7 ? 9 : 11;
                    continue;
                }
            }
            else {
                DWORD distance = rep1;
                if (decodeBit(&decoder, &probabilities->repG1[state])) {
                    distance = rep2;
                    if (decodeBit(&decoder, &probabilities->repG2[state])) {
                        distance = rep3;
                        rep3 = rep2;
                    }
                    rep2 = rep1;
                }
                rep1 = rep0;
                rep0 = distance;
            }
            length = decodeLength(&decoder, &probabilities->repLength, position);
            state = state < 7 ? 8 : 11;
        }
        else {
            rep3 = rep2;
            rep2 = rep1;
            rep1 = rep0;
            length = decodeLength(&decoder, &probabilities->length, position);
            state = state < 7 ? 7 : 10;
            DWORD slot = decodeTree(&decoder, probabilities->distanceSlot[min(length - 2, 3)], 6);
            rep0 = slot;
            if (slot >= 4) {
                int bitCount = (slot >> 1) - 1;
                rep0 = (2 | (slot & 1)) << bitCount;
                if (slot < 14)
                    rep0 += decodeReverseTree(&decoder, probabilities->distance + rep0 - slot, bitCount);
                else {
                    rep0 += decodeDirectBits(&decoder, bitCount - 4) << 4;
                    rep0 += decodeReverseTree(&decoder, probabilities->align, 4);
                }
            }
        }
        for (const BYTE *source = unpacked + offset - rep0 - 1; length-- && offset < size;)
            unpacked[offset++] = *source++;
    }
}
