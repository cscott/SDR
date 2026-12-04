package net.cscott.sdr.calls;

import static net.cscott.sdr.util.Tools.m;
import static net.cscott.sdr.util.Tools.p;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import net.cscott.jdoctest.Doctests;
import net.cscott.jutil.Factories;
import net.cscott.jutil.GenericMultiMap;
import net.cscott.jutil.MultiMap;
import net.cscott.sdr.calls.TaggedFormation.Tag;
import net.cscott.sdr.calls.ast.Expr;
import net.cscott.sdr.util.Box;
import net.cscott.sdr.util.Fraction;
import net.cscott.sdr.util.ListUtils;
import net.cscott.sdr.util.Point;
import net.cscott.sdr.util.Tools;

/**
 * The {@link MatcherList} contains matchers for various formations.
 * It mostly parallels {@link FormationList}, although there are
 * matchers for general formations which are a combination of
 * several formations in the formation list.
 *
 * @doc.test Apply STATIC_SQUARE matcher to a SQUARED_SET:
 *  js> MatcherList.STATIC_SQUARE.match(Formation.SQUARED_SET)
 *  AA^
 *  AA:
 *          3Gv  3Bv
 *     
 *     4B>            2G<
 *     
 *     4G>            2B<
 *     
 *          1B^  1G^
 *   [3G: BELLE; 3B: BEAU; 4B: BEAU; 2G: BELLE; 4G: BELLE; 2B: BEAU; 1B: BEAU; 1G: BELLE]
 * @doc.test Apply COUPLE matcher to a SQUARED_SET:
 *  js> fm = MatcherList.COUPLE.match(Formation.SQUARED_SET)
 *       AAv
 *  
 *  BB>       CC<
 *  
 *       DD^
 *  AA:
 *     3B^  3G^
 *   [3B: BEAU; 3G: BELLE]
 *  BB:
 *     4B^  4G^
 *   [4B: BEAU; 4G: BELLE]
 *  CC:
 *     2B^  2G^
 *   [2B: BEAU; 2G: BELLE]
 *  DD:
 *     1B^  1G^
 *   [1B: BEAU; 1G: BELLE]
 *  js> fm.matches.size()
 *  4
 *  js> fm.meta.dancers().size()
 *  4
 * @doc.test Apply COUPLE matcher to FOUR_SQUARE:
 *  js> fm = MatcherList.COUPLE.match(Formation.FOUR_SQUARE)
 *  AAv
 *  
 *  BB^
 *  AA:
 *     3B^  3G^
 *   [3B: BEAU; 3G: BELLE]
 *  BB:
 *     1B^  1G^
 *   [1B: BEAU; 1G: BELLE]
 * @doc.test Apply FACING_DANCERS matcher to FOUR_SQUARE:
 *  js> fm = MatcherList.FACING_DANCERS.match(Formation.FOUR_SQUARE)
 *  AAv  BB^
 *  AA:
 *     1Bv
 *     
 *     3G^
 *   [1B: TRAILER; 3G: TRAILER]
 *  BB:
 *     3Bv
 *     
 *     1G^
 *   [3B: TRAILER; 1G: TRAILER]
 * @doc.test Apply FACING_COUPLES matcher to FOUR_SQUARE:
 *  js> fm = MatcherList.FACING_COUPLES.match(Formation.FOUR_SQUARE)
 *  AA^
 *  AA:
 *     3Gv  3Bv
 *     
 *     1B^  1G^
 *   [3G: BELLE,TRAILER; 3B: BEAU,TRAILER; 1B: BEAU,TRAILER; 1G: BELLE,TRAILER]
 * @doc.test Apply RH_MINIWAVE matcher to PARALLEL_RH_WAVES:
 *  js> fm = MatcherList.RH_MINIWAVE.match(FormationList.PARALLEL_RH_WAVES)
 *  AA^  BBv
 *  
 *  CC^  DDv
 *  AA:
 *     ^    v
 *   [ph: BEAU; ph: BEAU]
 *  BB:
 *     ^    v
 *   [ph: BEAU; ph: BEAU]
 *  CC:
 *     ^    v
 *   [ph: BEAU; ph: BEAU]
 *  DD:
 *     ^    v
 *   [ph: BEAU; ph: BEAU]
 */
@Doctests
public class MatcherList {
    private MatcherList() {}

    // universal matcher
    public static final Matcher ANY = new Matcher() {
        public FormationMatch match(Formation f) throws NoMatchException {
            TaggedFormation tf = TaggedFormation.coerce(f);
            Formation meta = FormationList.SINGLE_DANCER;
            Dancer metaDancer = meta.dancers().iterator().next();
            return new FormationMatch(meta, m(p(metaDancer, tf)),
                                      Collections.<Dancer>emptySet(),
                                      Collections.<Dancer>emptySet());
        }
        public String getName() { return "ANY"; }
    };
    // 0-person matchers
    public static final Matcher NONE = new Matcher() {
        public FormationMatch match(Formation f) throws NoMatchException {
            throw new NoMatchException("NONE", "NONE matcher used");
        }
        public String getName() { return "NONE"; }
    };
    // 1-person matchers
    public static final Matcher SINGLE_DANCER =
        GeneralFormationMatcher.makeMatcher(FormationList.SINGLE_DANCER);
    // 2-person matchers
    public static final Matcher GENERAL_PARTNERS =
        GeneralFormationMatcher.makeMatcher(FormationList.GENERAL_PARTNERS);
    public static final Matcher GENERAL_TANDEM =
        GeneralFormationMatcher.makeMatcher(FormationList.GENERAL_TANDEM);
    // this matcher has an extra underscore because the parser treats it
    // as two items: the number one, and the identifier x2.
    public static final Matcher _1_X2 =
        Tagger.autotag2
            (GeneralFormationMatcher.makeMatcher(FormationList._1x2));
    public static final Matcher COUPLE =
        GeneralFormationMatcher.makeMatcher(FormationList.COUPLE);
    public static final Matcher COUPLE_NO_TAGS =
        GeneralFormationMatcher.makeMatcher(FormationList.COUPLE_NO_TAGS);
    public static final Matcher FACING_DANCERS =
        GeneralFormationMatcher.makeMatcher(FormationList.FACING_DANCERS);
    public static final Matcher BACK_TO_BACK_DANCERS =
        GeneralFormationMatcher.makeMatcher(FormationList.BACK_TO_BACK_DANCERS);
    public static final Matcher TANDEM =
        GeneralFormationMatcher.makeMatcher(FormationList.TANDEM);
    public static final Matcher RH_MINIWAVE =
        GeneralFormationMatcher.makeMatcher(FormationList.RH_MINIWAVE);
    public static final Matcher LH_MINIWAVE =
        GeneralFormationMatcher.makeMatcher(FormationList.LH_MINIWAVE);
    public static final Matcher MINIWAVE =
        OR("MINIWAVE", RH_MINIWAVE, LH_MINIWAVE);

    // 3-person matchers
    public static final Matcher _1_X3 =
        GeneralFormationMatcher.makeMatcher(FormationList._1x3);
    public static final Matcher GENERAL_LINE_OF_3 =
        GeneralFormationMatcher.makeMatcher(FormationList.GENERAL_LINE_OF_3);
    public static final Matcher RH_TRIANGLE =
        GeneralFormationMatcher.makeMatcher(FormationList.RH_TRIANGLE);
    public static final Matcher LH_TRIANGLE =
        GeneralFormationMatcher.makeMatcher(FormationList.LH_TRIANGLE);
    public static final Matcher TRIANGLE =
        OR("TRIANGLE", RH_TRIANGLE, LH_TRIANGLE);
    public static final Matcher GENERAL_WAVE_BASED_TRIANGLE =
        Tagger.autotag2(GeneralFormationMatcher.makeMatcher
                        (FormationList.GENERAL_WAVE_BASED_TRIANGLE));
    public static final Matcher GENERAL_TANDEM_BASED_TRIANGLE =
        Tagger.autotag2(GeneralFormationMatcher.makeMatcher
                        (FormationList.GENERAL_TANDEM_BASED_TRIANGLE));
    public static final Matcher GENERAL_TRIANGLE =
        OR("GENERAL TRIANGLE",
           GENERAL_WAVE_BASED_TRIANGLE, GENERAL_TANDEM_BASED_TRIANGLE);
    public static final Matcher TRIANGLE_SPOTS =
        Tagger.autotag2
            (GeneralFormationMatcher.makeMatcher(FormationList.TRIANGLE_SPOTS));

    // 4-person matchers
    public static final Matcher GENERAL_LINE =
        Tagger.autotag2
            (GeneralFormationMatcher.makeMatcher(FormationList.GENERAL_LINE));
    public static final Matcher GENERAL_COLUMN =
        Tagger.autotag2
            (GeneralFormationMatcher.makeMatcher(FormationList.GENERAL_COLUMN));
    // this matcher has an extra underscore because the parser treats it
    // as two items: the number one, and the identifier x4.
    public static final Matcher _1_X4 =
        Tagger.autotag2
            (GeneralFormationMatcher.makeMatcher(FormationList._1x4));
    // this matcher has an extra underscore because the parser treats it
    // as two items: the number two, and the identifier x2.
    public static final Matcher _2_X2 =
        Tagger.autotag2
            (GeneralFormationMatcher.makeMatcher(FormationList._2x2));
    public static final Matcher SINGLE_STATIC_SQUARE =
        GeneralFormationMatcher.makeMatcher(FormationList.SINGLE_STATIC_SQUARE);
    public static final Matcher FACING_COUPLES =
        GeneralFormationMatcher.makeMatcher(FormationList.FACING_COUPLES);
    public static final Matcher BACK_TO_BACK_COUPLES =
        GeneralFormationMatcher.makeMatcher(FormationList.BACK_TO_BACK_COUPLES);
    public static final Matcher TANDEM_COUPLES =
        GeneralFormationMatcher.makeMatcher(FormationList.TANDEM_COUPLES);
    public static final Matcher RH_OCEAN_WAVE =
        GeneralFormationMatcher.makeMatcher(FormationList.RH_OCEAN_WAVE);
    public static final Matcher LH_OCEAN_WAVE =
        GeneralFormationMatcher.makeMatcher(FormationList.LH_OCEAN_WAVE);
    public static final Matcher OCEAN_WAVE =
        OR("OCEAN WAVE", RH_OCEAN_WAVE, LH_OCEAN_WAVE);
    public static final Matcher RH_BOX =
        GeneralFormationMatcher.makeMatcher(FormationList.RH_BOX);
    public static final Matcher LH_BOX =
        GeneralFormationMatcher.makeMatcher(FormationList.LH_BOX);
    public static final Matcher BOX =
        OR("BOX", RH_BOX, LH_BOX);
    public static final Matcher INVERTED_BOX =
        GeneralFormationMatcher.makeMatcher(FormationList.INVERTED_BOX);
    public static final Matcher RH_IN_PINWHEEL =
        GeneralFormationMatcher.makeMatcher(FormationList.RH_IN_PINWHEEL);
    public static final Matcher LH_IN_PINWHEEL =
        GeneralFormationMatcher.makeMatcher(FormationList.LH_IN_PINWHEEL);
    public static final Matcher RH_OUT_PINWHEEL =
        GeneralFormationMatcher.makeMatcher(FormationList.RH_OUT_PINWHEEL);
    public static final Matcher LH_OUT_PINWHEEL =
        GeneralFormationMatcher.makeMatcher(FormationList.LH_OUT_PINWHEEL);
    public static final Matcher RH_SINGLE_QUARTER_ZEE =
        GeneralFormationMatcher.makeMatcher(FormationList.RH_SINGLE_QUARTER_ZEE);
    public static final Matcher LH_SINGLE_QUARTER_ZEE =
        GeneralFormationMatcher.makeMatcher(FormationList.LH_SINGLE_QUARTER_ZEE);
    public static final Matcher SINGLE_QUARTER_ZEE =
        OR("SINGLE 1/4 ZEE", RH_SINGLE_QUARTER_ZEE, LH_SINGLE_QUARTER_ZEE);
    public static final Matcher RH_SINGLE_THREE_QUARTER_ZEE =
        GeneralFormationMatcher.makeMatcher(FormationList.RH_SINGLE_THREE_QUARTER_ZEE);
    public static final Matcher LH_SINGLE_THREE_QUARTER_ZEE =
        GeneralFormationMatcher.makeMatcher(FormationList.LH_SINGLE_THREE_QUARTER_ZEE);
    public static final Matcher SINGLE_THREE_QUARTER_ZEE =
        OR("SINGLE 3/4 ZEE", RH_SINGLE_THREE_QUARTER_ZEE, LH_SINGLE_THREE_QUARTER_ZEE);
    public static final Matcher RH_SINGLE_ZEE_SPOTS =
        Tagger.autotag2
            (GeneralFormationMatcher.makeMatcher(FormationList.RH_SINGLE_ZEE_SPOTS));
    public static final Matcher LH_SINGLE_ZEE_SPOTS =
        Tagger.autotag2
            (GeneralFormationMatcher.makeMatcher(FormationList.LH_SINGLE_ZEE_SPOTS));
    public static final Matcher SINGLE_ZEE_SPOTS =
        OR("SINGLE ZEE SPOTS", RH_SINGLE_ZEE_SPOTS, LH_SINGLE_ZEE_SPOTS);
    public static final Matcher ONE_FACED_LINE =
        GeneralFormationMatcher.makeMatcher(FormationList.ONE_FACED_LINE);
    public static final Matcher RH_TWO_FACED_LINE =
        GeneralFormationMatcher.makeMatcher(FormationList.RH_TWO_FACED_LINE);
    public static final Matcher LH_TWO_FACED_LINE =
        GeneralFormationMatcher.makeMatcher(FormationList.LH_TWO_FACED_LINE);
    public static final Matcher TWO_FACED_LINE =
        OR("TWO-FACED LINE", RH_TWO_FACED_LINE, LH_TWO_FACED_LINE);
    public static final Matcher SINGLE_INVERTED_LINE =
        GeneralFormationMatcher.makeMatcher(FormationList.SINGLE_INVERTED_LINE);
    public static final Matcher RH_THREE_AND_ONE_LINE =
        GeneralFormationMatcher.makeMatcher(FormationList.RH_THREE_AND_ONE_LINE);
    public static final Matcher LH_THREE_AND_ONE_LINE =
        GeneralFormationMatcher.makeMatcher(FormationList.LH_THREE_AND_ONE_LINE);
    public static final Matcher THREE_AND_ONE_LINE =
        OR("THREE-AND-ONE LINE", RH_THREE_AND_ONE_LINE, LH_THREE_AND_ONE_LINE);
    public static final Matcher LINE =
        OR("LINE", ONE_FACED_LINE, RH_TWO_FACED_LINE, LH_TWO_FACED_LINE,
           RH_OCEAN_WAVE, LH_OCEAN_WAVE, SINGLE_INVERTED_LINE,
           RH_THREE_AND_ONE_LINE, LH_THREE_AND_ONE_LINE);
    public static final Matcher GENERAL_DIAMOND =
        GeneralFormationMatcher.makeMatcher(FormationList.GENERAL_DIAMOND);
    public static final Matcher GENERAL_TALL_DIAMOND =
        GeneralFormationMatcher.makeMatcher(FormationList.GENERAL_TALL_DIAMOND);
    public static final Matcher GENERAL_ASYM_DIAMOND =
        GeneralFormationMatcher.makeMatcher(FormationList.GENERAL_ASYM_DIAMOND);
    public static final Matcher RH_DIAMOND =
        GeneralFormationMatcher.makeMatcher(FormationList.RH_DIAMOND);
    public static final Matcher RH_FACING_DIAMOND =
        GeneralFormationMatcher.makeMatcher(FormationList.RH_FACING_DIAMOND);
    public static final Matcher LH_DIAMOND =
        GeneralFormationMatcher.makeMatcher(FormationList.LH_DIAMOND);
    public static final Matcher LH_FACING_DIAMOND =
        GeneralFormationMatcher.makeMatcher(FormationList.LH_FACING_DIAMOND);
    public static final Matcher FACING_DIAMOND =
        OR("FACING DIAMOND", RH_FACING_DIAMOND, LH_FACING_DIAMOND);
    public static final Matcher MIXED_FACING_DIAMOND =
        mixed("MIXED FACING DIAMOND", FormationList.RH_FACING_DIAMOND, FormationList.LH_FACING_DIAMOND);
    public static final Matcher DIAMOND =
        OR("DIAMOND", RH_DIAMOND, LH_DIAMOND, RH_FACING_DIAMOND, LH_FACING_DIAMOND);
    public static final Matcher MIXED_DIAMOND =
        mixed("MIXED DIAMOND", FormationList.RH_DIAMOND, FormationList.LH_DIAMOND, FormationList.RH_FACING_DIAMOND, FormationList.LH_FACING_DIAMOND);
    public static final Matcher RH_STAR =
        GeneralFormationMatcher.makeMatcher(FormationList.RH_STAR);
    public static final Matcher LH_STAR =
        GeneralFormationMatcher.makeMatcher(FormationList.LH_STAR);
    public static final Matcher STAR =
        OR("STAR", RH_STAR, LH_STAR);
    public static final Matcher RH_SINGLE_PROMENADE =
        GeneralFormationMatcher.makeMatcher(FormationList.RH_SINGLE_PROMENADE);
    public static final Matcher LH_SINGLE_PROMENADE =
        GeneralFormationMatcher.makeMatcher(FormationList.LH_SINGLE_PROMENADE);
    public static final Matcher GENERAL_SINGLE_QUARTER_TAG =
        GeneralFormationMatcher.makeMatcher(FormationList.GENERAL_SINGLE_QUARTER_TAG);
    public static final Matcher GENERAL_ASYM_SINGLE_QUARTER_TAG =
        GeneralFormationMatcher.makeMatcher(FormationList.GENERAL_ASYM_SINGLE_QUARTER_TAG);
    public static final Matcher RH_SINGLE_QUARTER_TAG =
        GeneralFormationMatcher.makeMatcher(FormationList.RH_SINGLE_QUARTER_TAG);
    public static final Matcher LH_SINGLE_QUARTER_TAG =
        GeneralFormationMatcher.makeMatcher(FormationList.LH_SINGLE_QUARTER_TAG);
    public static final Matcher SINGLE_QUARTER_TAG =
        OR("SINGLE 1/4 TAG", RH_SINGLE_QUARTER_TAG, LH_SINGLE_QUARTER_TAG);
    public static final Matcher RH_SINGLE_THREE_QUARTER_TAG =
        GeneralFormationMatcher.makeMatcher(FormationList.RH_SINGLE_THREE_QUARTER_TAG);
    public static final Matcher LH_SINGLE_THREE_QUARTER_TAG =
        GeneralFormationMatcher.makeMatcher(FormationList.LH_SINGLE_THREE_QUARTER_TAG);
    public static final Matcher SINGLE_THREE_QUARTER_TAG =
        OR("SINGLE 3/4 TAG", RH_SINGLE_THREE_QUARTER_TAG, LH_SINGLE_THREE_QUARTER_TAG);

    // 6-person matchers

    public static final Matcher GENERAL_LINE_OF_6 =
        GeneralFormationMatcher.makeMatcher(FormationList.GENERAL_LINE_OF_6);

    // 8-person matchers

    // this matcher has an extra underscore because the parser treats it
    // as two items: the number one, and the identifier x8.
    public static final Matcher _1_X8 =
        Tagger.autotag4
            (GeneralFormationMatcher.makeMatcher(FormationList._1x8));
    // this matcher has an extra underscore because the parser treats it
    // as two items: the number two, and the identifier x4.
    public static final Matcher _2_X4 =
        Tagger.autotag4
            (GeneralFormationMatcher.makeMatcher(FormationList._2x4));
    public static final Matcher PARALLEL_GENERAL_LINES =
        Tagger.autotag4
            (GeneralFormationMatcher.makeMatcher(FormationList.PARALLEL_GENERAL_LINES));
    public static final Matcher GENERAL_COLUMNS =
        Tagger.autotag4
            (GeneralFormationMatcher.makeMatcher(FormationList.GENERAL_COLUMNS));
    public static final Matcher STATIC_SQUARE =
        GeneralFormationMatcher.makeMatcher(FormationList.STATIC_SQUARE);
    public static final Matcher STATIC_SQUARE_FACING_OUT =
        GeneralFormationMatcher.makeMatcher(FormationList.STATIC_SQUARE_FACING_OUT);
    public static final Matcher SINGLE_FILE_PROMENADE =
        GeneralFormationMatcher.makeMatcher(FormationList.SINGLE_FILE_PROMENADE);
    public static final Matcher REVERSE_SINGLE_FILE_PROMENADE =
        GeneralFormationMatcher.makeMatcher(FormationList.REVERSE_SINGLE_FILE_PROMENADE);
    public static final Matcher RH_ALAMO_RING =
        GeneralFormationMatcher.makeMatcher(FormationList.RH_ALAMO_RING);
    public static final Matcher LH_ALAMO_RING =
        GeneralFormationMatcher.makeMatcher(FormationList.LH_ALAMO_RING);
    public static final Matcher ALAMO_RING =
        OR("ALAMO RING", RH_ALAMO_RING, LH_ALAMO_RING);
    public static final Matcher O_SPOTS =
        GeneralFormationMatcher.makeMatcher(FormationList.O_SPOTS);
    public static final Matcher TWIN_DIAMOND_SPOTS =
        GeneralFormationMatcher.makeMatcher(FormationList.TWIN_DIAMOND_SPOTS);
    public static final Matcher TWIN_TALL_DIAMOND_SPOTS =
        GeneralFormationMatcher.makeMatcher(FormationList.TWIN_TALL_DIAMOND_SPOTS);
    public static final Matcher TALL_QUARTER_TAG_SPOTS =
        GeneralFormationMatcher.makeMatcher(FormationList.TALL_QUARTER_TAG_SPOTS);
    public static final Matcher DIAMOND_SPOTS =
        GeneralFormationMatcher.makeMatcher(FormationList.DIAMOND_SPOTS);
    public static final Matcher TALL_DIAMOND_SPOTS =
        GeneralFormationMatcher.makeMatcher(FormationList.TALL_DIAMOND_SPOTS);
    public static final Matcher ASYM_DIAMOND_SPOTS =
        GeneralFormationMatcher.makeMatcher(FormationList.ASYM_DIAMOND_SPOTS);
    public static final Matcher PROMENADE =
        GeneralFormationMatcher.makeMatcher(FormationList.PROMENADE);
    public static final Matcher WRONG_WAY_PROMENADE =
        GeneralFormationMatcher.makeMatcher(FormationList.WRONG_WAY_PROMENADE);
    public static final Matcher STAR_PROMENADE =
        GeneralFormationMatcher.makeMatcher(FormationList.STAR_PROMENADE);
    public static final Matcher WRONG_WAY_STAR_PROMENADE =
        GeneralFormationMatcher.makeMatcher(FormationList.WRONG_WAY_STAR_PROMENADE);
    public static final Matcher THAR =
        GeneralFormationMatcher.makeMatcher(FormationList.THAR);
    public static final Matcher WRONG_WAY_THAR =
        GeneralFormationMatcher.makeMatcher(FormationList.WRONG_WAY_THAR);
    public static final Matcher RIGHT_AND_LEFT_GRAND =
        GeneralFormationMatcher.makeMatcher(FormationList.RIGHT_AND_LEFT_GRAND);
    public static final Matcher RIGHT_AND_LEFT_GRAND_DIAMOND =
        GeneralFormationMatcher.makeMatcher(FormationList.RIGHT_AND_LEFT_GRAND_DIAMOND);
    public static final Matcher LEFT_AND_RIGHT_GRAND =
        GeneralFormationMatcher.makeMatcher(FormationList.LEFT_AND_RIGHT_GRAND);
    public static final Matcher FACING_LINES =
        GeneralFormationMatcher.makeMatcher(FormationList.FACING_LINES);
    public static final Matcher EIGHT_CHAIN_THRU =
        GeneralFormationMatcher.makeMatcher(FormationList.EIGHT_CHAIN_THRU);
    public static final Matcher SINGLE_EIGHT_CHAIN_THRU =
        GeneralFormationMatcher.makeMatcher(FormationList.SINGLE_EIGHT_CHAIN_THRU);
    public static final Matcher TRADE_BY =
        GeneralFormationMatcher.makeMatcher(FormationList.TRADE_BY);
    public static final Matcher SINGLE_TRADE_BY =
        GeneralFormationMatcher.makeMatcher(FormationList.SINGLE_TRADE_BY);
    public static final Matcher DOUBLE_PASS_THRU =
        GeneralFormationMatcher.makeMatcher(FormationList.DOUBLE_PASS_THRU);
    public static final Matcher SINGLE_DOUBLE_PASS_THRU =
        GeneralFormationMatcher.makeMatcher(FormationList.SINGLE_DOUBLE_PASS_THRU);
    public static final Matcher COMPLETED_DOUBLE_PASS_THRU =
        GeneralFormationMatcher.makeMatcher(FormationList.COMPLETED_DOUBLE_PASS_THRU);
    public static final Matcher COMPLETED_SINGLE_DOUBLE_PASS_THRU =
        GeneralFormationMatcher.makeMatcher(FormationList.COMPLETED_SINGLE_DOUBLE_PASS_THRU);
    public static final Matcher LINES_FACING_OUT =
        GeneralFormationMatcher.makeMatcher(FormationList.LINES_FACING_OUT);
    public static final Matcher PARALLEL_RH_WAVES =
        GeneralFormationMatcher.makeMatcher(FormationList.PARALLEL_RH_WAVES);
    public static final Matcher PARALLEL_LH_WAVES =
        GeneralFormationMatcher.makeMatcher(FormationList.PARALLEL_LH_WAVES);
    public static final Matcher PARALLEL_WAVES =
        OR("PARALLEL WAVES", PARALLEL_RH_WAVES, PARALLEL_LH_WAVES);
    public static final Matcher PARALLEL_RH_TWO_FACED_LINES =
        GeneralFormationMatcher.makeMatcher(FormationList.PARALLEL_RH_TWO_FACED_LINES);
    public static final Matcher PARALLEL_LH_TWO_FACED_LINES =
        GeneralFormationMatcher.makeMatcher(FormationList.PARALLEL_LH_TWO_FACED_LINES);
    public static final Matcher PARALLEL_TWO_FACED_LINES =
        OR("PARALLEL TWO-FACED LINES", PARALLEL_RH_TWO_FACED_LINES, PARALLEL_LH_TWO_FACED_LINES);
    public static final Matcher RH_COLUMN =
        GeneralFormationMatcher.makeMatcher(FormationList.RH_COLUMN);
    public static final Matcher LH_COLUMN =
        GeneralFormationMatcher.makeMatcher(FormationList.LH_COLUMN);
    public static final Matcher COLUMN =
        OR("COLUMN", RH_COLUMN, LH_COLUMN);
    public static final Matcher TRANS_RH_COLUMN =
        GeneralFormationMatcher.makeMatcher(FormationList.TRANS_RH_COLUMN);
    public static final Matcher TRANS_LH_COLUMN =
        GeneralFormationMatcher.makeMatcher(FormationList.TRANS_LH_COLUMN);
    public static final Matcher TRANS_COLUMN =
        OR("TRANS COLUMN", TRANS_RH_COLUMN, TRANS_LH_COLUMN);
    public static final Matcher ENDS_IN_INVERTED_LINES =
        GeneralFormationMatcher.makeMatcher(FormationList.ENDS_IN_INVERTED_LINES);
    public static final Matcher ENDS_OUT_INVERTED_LINES =
        GeneralFormationMatcher.makeMatcher(FormationList.ENDS_OUT_INVERTED_LINES);
    public static final Matcher INVERTED_LINES =
        OR("INVERTED LINES", ENDS_IN_INVERTED_LINES, ENDS_OUT_INVERTED_LINES);
    public static final Matcher GENERAL_QUARTER_TAG =
        GeneralFormationMatcher.makeMatcher(FormationList.GENERAL_QUARTER_TAG);
    public static final Matcher RH_QUARTER_TAG =
        GeneralFormationMatcher.makeMatcher(FormationList.RH_QUARTER_TAG);
    public static final Matcher LH_QUARTER_TAG =
        GeneralFormationMatcher.makeMatcher(FormationList.LH_QUARTER_TAG);
    public static final Matcher QUARTER_TAG =
        OR("1/4 TAG", RH_QUARTER_TAG, LH_QUARTER_TAG);
    public static final Matcher RH_THREE_QUARTER_TAG =
        GeneralFormationMatcher.makeMatcher(FormationList.RH_THREE_QUARTER_TAG);
    public static final Matcher LH_THREE_QUARTER_TAG =
        GeneralFormationMatcher.makeMatcher(FormationList.LH_THREE_QUARTER_TAG);
    public static final Matcher THREE_QUARTER_TAG =
        OR("3/4 TAG", RH_THREE_QUARTER_TAG, LH_THREE_QUARTER_TAG);
    public static final Matcher RH_QUARTER_LINE =
        GeneralFormationMatcher.makeMatcher(FormationList.RH_QUARTER_LINE);
    public static final Matcher LH_QUARTER_LINE =
        GeneralFormationMatcher.makeMatcher(FormationList.LH_QUARTER_LINE);
    public static final Matcher QUARTER_LINE =
        OR("1/4 LINE", RH_QUARTER_LINE, LH_QUARTER_LINE);
    public static final Matcher RH_THREE_QUARTER_LINE =
        GeneralFormationMatcher.makeMatcher(FormationList.RH_THREE_QUARTER_LINE);
    public static final Matcher LH_THREE_QUARTER_LINE =
        GeneralFormationMatcher.makeMatcher(FormationList.LH_THREE_QUARTER_LINE);
    public static final Matcher THREE_QUARTER_LINE =
        OR("3/4 LINE", RH_THREE_QUARTER_LINE, LH_THREE_QUARTER_LINE);
    public static final Matcher RH_TWIN_DIAMONDS =
        GeneralFormationMatcher.makeMatcher(FormationList.RH_TWIN_DIAMONDS);
    public static final Matcher LH_TWIN_DIAMONDS =
        GeneralFormationMatcher.makeMatcher(FormationList.LH_TWIN_DIAMONDS);
    public static final Matcher TWIN_DIAMONDS =
        OR("TWIN DIAMONDS", RH_TWIN_DIAMONDS, LH_TWIN_DIAMONDS);
    public static final Matcher RH_POINT_TO_POINT_DIAMONDS =
        GeneralFormationMatcher.makeMatcher(FormationList.RH_POINT_TO_POINT_DIAMONDS);
    public static final Matcher LH_POINT_TO_POINT_DIAMONDS =
        GeneralFormationMatcher.makeMatcher(FormationList.LH_POINT_TO_POINT_DIAMONDS);
    public static final Matcher POINT_TO_POINT_DIAMONDS =
        OR("POINT-TO-POINT DIAMONDS", RH_POINT_TO_POINT_DIAMONDS, LH_POINT_TO_POINT_DIAMONDS);
    public static final Matcher RH_POINT_TO_POINT_FACING_DIAMONDS =
        GeneralFormationMatcher.makeMatcher(FormationList.RH_POINT_TO_POINT_FACING_DIAMONDS);
    public static final Matcher LH_POINT_TO_POINT_FACING_DIAMONDS =
        GeneralFormationMatcher.makeMatcher(FormationList.LH_POINT_TO_POINT_FACING_DIAMONDS);
    public static final Matcher POINT_TO_POINT_FACING_DIAMONDS =
        OR("POINT-TO-POINT FACING DIAMONDS", RH_POINT_TO_POINT_FACING_DIAMONDS, LH_POINT_TO_POINT_FACING_DIAMONDS);
    public static final Matcher RH_TWIN_FACING_DIAMONDS =
        GeneralFormationMatcher.makeMatcher(FormationList.RH_TWIN_FACING_DIAMONDS);
    public static final Matcher LH_TWIN_FACING_DIAMONDS =
        GeneralFormationMatcher.makeMatcher(FormationList.LH_TWIN_FACING_DIAMONDS);
    public static final Matcher TWIN_FACING_DIAMONDS =
        OR("TWIN FACING DIAMONDS", RH_TWIN_FACING_DIAMONDS, LH_TWIN_FACING_DIAMONDS);
    public static final Matcher TWIN_GENERAL_DIAMONDS =
        GeneralFormationMatcher.makeMatcher(FormationList.TWIN_GENERAL_DIAMONDS);
    public static final Matcher POINT_TO_POINT_GENERAL_DIAMONDS =
        GeneralFormationMatcher.makeMatcher(FormationList.POINT_TO_POINT_GENERAL_DIAMONDS);
    public static final Matcher CONCENTRIC_GENERAL_DIAMONDS =
        GeneralFormationMatcher.makeMatcher(FormationList.CONCENTRIC_GENERAL_DIAMONDS);
    public static final Matcher RH_HOURGLASS =
        GeneralFormationMatcher.makeMatcher(FormationList.RH_HOURGLASS);
    public static final Matcher LH_HOURGLASS =
        GeneralFormationMatcher.makeMatcher(FormationList.LH_HOURGLASS);
    public static final Matcher GENERAL_HOURGLASS =
        GeneralFormationMatcher.makeMatcher(FormationList.GENERAL_HOURGLASS);
    public static final Matcher HOURGLASS =
        OR("HOURGLASS", RH_HOURGLASS, LH_HOURGLASS);
    public static final Matcher RH_TIDAL_WAVE =
        GeneralFormationMatcher.makeMatcher(FormationList.RH_TIDAL_WAVE);
    public static final Matcher LH_TIDAL_WAVE =
        GeneralFormationMatcher.makeMatcher(FormationList.LH_TIDAL_WAVE);
    public static final Matcher TIDAL_WAVE =
        OR("TIDAL WAVE", RH_TIDAL_WAVE, LH_TIDAL_WAVE);
    public static final Matcher RH_TIDAL_TWO_FACED_LINE =
        GeneralFormationMatcher.makeMatcher(FormationList.RH_TIDAL_TWO_FACED_LINE);
    public static final Matcher LH_TIDAL_TWO_FACED_LINE =
        GeneralFormationMatcher.makeMatcher(FormationList.LH_TIDAL_TWO_FACED_LINE);
    public static final Matcher TIDAL_TWO_FACED_LINE =
        OR("TIDAL TWO-FACED LINE", RH_TIDAL_TWO_FACED_LINE, LH_TIDAL_TWO_FACED_LINE);
    public static final Matcher RH_TIDAL_LINE =
        GeneralFormationMatcher.makeMatcher(FormationList.RH_TIDAL_LINE);
    public static final Matcher LH_TIDAL_LINE =
        GeneralFormationMatcher.makeMatcher(FormationList.LH_TIDAL_LINE);
    public static final Matcher TIDAL_LINE =
        OR("TIDAL LINE", RH_TIDAL_LINE, LH_TIDAL_LINE);
    public static final Matcher GENERAL_TIDAL_LINE =
        GeneralFormationMatcher.makeMatcher(FormationList.GENERAL_TIDAL_LINE);
    public static final Matcher RH_GALAXY =
        GeneralFormationMatcher.makeMatcher(FormationList.RH_GALAXY);
    public static final Matcher LH_GALAXY =
        GeneralFormationMatcher.makeMatcher(FormationList.LH_GALAXY);
    public static final Matcher GENERAL_GALAXY =
        GeneralFormationMatcher.makeMatcher(FormationList.GENERAL_GALAXY);
    public static final Matcher GALAXY =
        OR("GALAXY", RH_GALAXY, LH_GALAXY);
    public static final Matcher GENERAL_SPINDLE =
        GeneralFormationMatcher.makeMatcher(FormationList.GENERAL_SPINDLE);
    public static final Matcher GENERAL_1_X3_DIAMOND =
        GeneralFormationMatcher.makeMatcher(FormationList.GENERAL_1x3_DIAMOND);
    public static final Matcher O_DOUBLE_PASS_THRU =
        GeneralFormationMatcher.makeMatcher(FormationList.O_DOUBLE_PASS_THRU);
    public static final Matcher GENERAL_O =
        GeneralFormationMatcher.makeMatcher(FormationList.GENERAL_O);
    public static final Matcher BUTTERFLY_DOUBLE_PASS_THRU =
        GeneralFormationMatcher.makeMatcher(FormationList.BUTTERFLY_DOUBLE_PASS_THRU);
    public static final Matcher GENERAL_BUTTERFLY =
        GeneralFormationMatcher.makeMatcher(FormationList.GENERAL_BUTTERFLY);

    // 12-person matchers

    // this matcher has an extra underscore because the parser treats it
    // as two items: the number 1, and the identifier x12.
    public static final Matcher _1_X12 =
        GeneralFormationMatcher.makeMatcher(FormationList._1x12);
    // this matcher has an extra underscore because the parser treats it
    // as two items: the number 2, and the identifier x6.
    public static final Matcher _2_X6 =
        GeneralFormationMatcher.makeMatcher(FormationList._2x6);
    // this matcher has an extra underscore because the parser treats it
    // as two items: the number 3, and the identifier x4.
    public static final Matcher _3_X4 =
        GeneralFormationMatcher.makeMatcher(FormationList._3x4);
    public static final Matcher TRIPLE_GENERAL_H =
        GeneralFormationMatcher.makeMatcher(FormationList.TRIPLE_GENERAL_H);
    public static final Matcher TRIPLE_GENERAL_PLUS =
        GeneralFormationMatcher.makeMatcher(FormationList.TRIPLE_GENERAL_PLUS);
    public static final Matcher TRIPLE_GENERAL_LINES =
        GeneralFormationMatcher.makeMatcher(FormationList.TRIPLE_GENERAL_LINES);
    public static final Matcher TRIPLE_GENERAL_DIAMONDS =
        GeneralFormationMatcher.makeMatcher(FormationList.TRIPLE_GENERAL_DIAMONDS);
    public static final Matcher TRIPLE_GENERAL_TALL_DIAMONDS =
        GeneralFormationMatcher.makeMatcher(FormationList.TRIPLE_GENERAL_TALL_DIAMONDS);
    public static final Matcher TRIPLE_GENERAL_ASYM_DIAMONDS =
        GeneralFormationMatcher.makeMatcher(FormationList.TRIPLE_GENERAL_ASYM_DIAMONDS);
    public static final Matcher TRIPLE_POINT_TO_POINT_GENERAL_DIAMONDS =
        GeneralFormationMatcher.makeMatcher(FormationList.TRIPLE_POINT_TO_POINT_GENERAL_DIAMONDS);
    public static final Matcher TRIPLE_POINT_TO_POINT_GENERAL_TALL_DIAMONDS =
        GeneralFormationMatcher.makeMatcher(FormationList.TRIPLE_POINT_TO_POINT_GENERAL_TALL_DIAMONDS);
    // 16-person matchers
    public static final Matcher QUADRUPLE_GENERAL_LINES =
        GeneralFormationMatcher.makeMatcher(FormationList.QUADRUPLE_GENERAL_LINES);
    public static final Matcher QUADRUPLE_GENERAL_COLUMNS =
        GeneralFormationMatcher.makeMatcher(FormationList.QUADRUPLE_GENERAL_COLUMNS);
    // this matcher has an extra underscore because the parser treats it
    // as two items: the number four, and the identifier x4.
    public static final Matcher _4_X4 =
        GeneralFormationMatcher.makeMatcher(FormationList._4x4);

    // special purpose matchers
    public static final Matcher SPLIT_WIDE = new SplitMatcher(true);
    public static final Matcher SPLIT_TALL = new SplitMatcher(false);
    public static final Matcher CENTER_2 = new CenterMatcher(2);
    public static final Matcher CENTER_4 = new CenterMatcher(4);
    public static final Matcher CENTER_6 = new CenterMatcher(6);
    public static final Matcher CENTER_8 = new CenterMatcher(8);
    public static final Matcher CENTER_HALF = new CenterMatcher();
    /**
     * Algorithmically select the center N dancers from a formation.
     * @doc.test Finding the centers of a 4-person formation:
     *  js> // rotate the formation 1/2 just to get rid of the original tags
     *  js> f = FormationList.RH_OCEAN_WAVE.rotate(ExactRotation.ONE_HALF).
     *    >     mapStd([]); f.toStringDiagram()
     *  1B^  1Gv  3G^  3Bv
     *  js> MatcherList.CENTER_HALF.match(f)
     *  AA^
     *  AA:
     *     1B^  1Gv  3G^  3Bv
     *   [1G: CENTER; 3G: CENTER]
     *  js> MatcherList.CENTER_2.match(f)
     *  AA^
     *  AA:
     *     1B^  1Gv  3G^  3Bv
     *   [1G: CENTER; 3G: CENTER]
     *  js> MatcherList.CENTER_4.match(f)
     *  AA^
     *  AA:
     *     1B^  1Gv  3G^  3Bv
     *   [1B: CENTER; 1G: CENTER; 3G: CENTER; 3B: CENTER]
     *  js> try { MatcherList.CENTER_6.match(f); } catch (e) { print (e.javaException); }
     *  net.cscott.sdr.calls.NoMatchException: No match for CENTER(6): Can't find 6 center dancers
     * @doc.test Finding the centers of an 8-person formation:
     *  js> // rotate the formation 1/2 just to get rid of the original tags
     *  js> f = FormationList.RH_QUARTER_TAG.rotate(ExactRotation.ONE_HALF).
     *    >     mapStd([]); f.toStringDiagram()
     *       1Bv  1Gv
     *  
     *  2B^  2Gv  4G^  4Bv
     *  
     *       3G^  3B^
     *  js> MatcherList.CENTER_HALF.match(f)
     *  AA^
     *  AA:
     *          1Bv  1Gv
     *     
     *     2B^  2Gv  4G^  4Bv
     *     
     *          3G^  3B^
     *   [2B: CENTER; 2G: CENTER; 4G: CENTER; 4B: CENTER]
     *  js> MatcherList.CENTER_2.match(f)
     *  AA^
     *  AA:
     *          1Bv  1Gv
     *     
     *     2B^  2Gv  4G^  4Bv
     *     
     *          3G^  3B^
     *   [2G: CENTER; 4G: CENTER]
     *  js> MatcherList.CENTER_4.match(f)
     *  AA^
     *  AA:
     *          1Bv  1Gv
     *     
     *     2B^  2Gv  4G^  4Bv
     *     
     *          3G^  3B^
     *   [2B: CENTER; 2G: CENTER; 4G: CENTER; 4B: CENTER]
     *  js> MatcherList.CENTER_6.match(f)
     *  AA^
     *  AA:
     *          1Bv  1Gv
     *     
     *     2B^  2Gv  4G^  4Bv
     *     
     *          3G^  3B^
     *   [1B: CENTER; 1G: CENTER; 2G: CENTER; 4G: CENTER; 3G: CENTER; 3B: CENTER]
     * @doc.test Finding the center six of a sausage.
     *  js> // rotate the formation 1/2 just to get rid of the original tags
     *  js> f = FormationList.RH_COLUMN.rotate(ExactRotation.ONE_HALF).
     *    >     mapStd([]); f.toStringDiagram()
     *  1B^  1Gv
     *  
     *  2B^  2Gv
     *  
     *  4G^  4Bv
     *  
     *  3G^  3Bv
     *  js> ds = new DanceState(new DanceProgram(Program.C4), f); undefined
     *  js> Evaluator.parseAndEval(ds, 'circulate once and a half')
     *  js> ds.currentFormation().toStringDiagram()
     *    2B>
     *  
     *  4G^  1Bv
     *  
     *  3G^  1Gv
     *  
     *  3B^  2Gv
     *  
     *    4B<
     *  js> MatcherList.CENTER_6.match(ds.currentFormation())
     *  AA^
     *  AA:
     *       2B>
     *     
     *     4G^  1Bv
     *     
     *     3G^  1Gv
     *     
     *     3B^  2Gv
     *     
     *       4B<
     *   [4G: CENTER; 1B: CENTER; 3G: CENTER; 1G: CENTER; 3B: CENTER; 2G: CENTER]
     * @doc.test Note that the matching behavior can sometimes be surprising:
     *  js> // rotate the formation 1/2 just to get rid of the original tags
     *  js> f = FormationList.QUADRUPLE_GENERAL_LINES.rotate(ExactRotation.ONE_HALF);
     *    > f.toStringDiagram()
     *  |    |    |    |
     *  
     *  |    |    |    |
     *  
     *  |    |    |    |
     *  
     *  |    |    |    |
     *  js> // show only the "CENTER 8" dancers
     *  js> fm = MatcherList.CENTER_8.match(f);
     *    > f = fm.matches.values().iterator().next();
     *    > f = f.select(f.tagged(TaggedFormation.Tag.CENTER)).onlySelected();
     *    > f.toStringDiagram()
     *  |              |
     *  
     *       |    |
     *  
     *       |    |
     *  
     *  |              |
     */
    static class CenterMatcher extends Matcher {
        private final boolean half;
        private final int howMany;
        /** Select the center "half" of the formation. */
        CenterMatcher() {
            this.half = true;
            this.howMany = 0;
        }
        /** Select the center N dancers of the formation. */
        CenterMatcher(int i) {
            this.half = false;
            this.howMany = i;
        }
        @Override
        public FormationMatch match(Formation f) throws NoMatchException {
            int n = this.howMany;
            if (half) {
                assert (f.dancers().size() % 2) == 0;
                n = f.dancers().size() / 2;
            }
            // ok, order dancers by distance from the center
            // now take dancers from center out, skipping an entire group
            // if we can't take them all w/o going over 'n'
            // (ie, in an hourglass, the box points might be nearer than the
            //  diamond points, but we can't take them all w/o going over
            //  half the dancers)
            MultiMap<Fraction,Dancer> mm = new GenericMultiMap<>
                (Factories.<Fraction,Collection<Dancer>>treeMapFactory(),
                 Factories.<Dancer>linkedHashSetFactory());
            for (Dancer d: f.dancers()) {
                Position p = f.location(d);
                Fraction dist2 = p.toPoint().dist2(Point.ZERO);
                mm.add(dist2, d);
            }
            Set<Dancer> centerDancers = new LinkedHashSet<>();
            for (Fraction dist2 : mm.keySet()) {
                Collection<Dancer> group = mm.getValues(dist2);
                if (centerDancers.size()+group.size() > n)
                    continue; // skip this group
                centerDancers.addAll(group);
            }
            if (centerDancers.size() != n)
                throw new NoMatchException(getName(),
                                           "Can't find "+n+" center dancers");
            // ok, apply the tags
            MultiMap<Dancer,Tag> newTags = new GenericMultiMap<>();
            for (Dancer d : centerDancers)
                newTags.add(d, Tag.CENTER);
            TaggedFormation tf = new TaggedFormation(f, newTags);
            Formation meta = FormationList.SINGLE_DANCER;
            return new FormationMatch
                (meta,
                 Tools.m(Tools.p(meta.dancers().iterator().next(), tf)),
                 Collections.<Dancer>emptySet(), Collections.<Dancer>emptySet());
        }
        @Override
        public String getName() {
            if (half) return "CENTER HALF";
            return "CENTER("+howMany+")";
        }
    }
    /**
     * Algorithmically split the formation along the given axis.
     * @doc.test Splitting ocean waves.
     *  js> f = FormationList.PARALLEL_RH_WAVES.mapStd([]);
     *    > f.toStringDiagram("|");
     *  |1B^  1Gv  2B^  2Gv
     *  |
     *  |4G^  4Bv  3G^  3Bv
     *  js> MatcherList.SPLIT_WIDE.match(f);
     *  AA^  BB^
     *  AA:
     *     1B^  1Gv
     *     
     *     4G^  4Bv
     *  BB:
     *     2B^  2Gv
     *     
     *     3G^  3Bv
     *  js> MatcherList.SPLIT_TALL.match(f);
     *  AA^
     *  
     *  BB^
     *  AA:
     *     1B^  1Gv  2B^  2Gv
     *  BB:
     *     4G^  4Bv  3G^  3Bv
     * @doc.test Splitting a tidal wave.
     *  js> f = FormationList.RH_TIDAL_WAVE.mapStd([]); f.toStringDiagram("|");
     *  |1B^  1Gv  2B^  2Gv  4G^  4Bv  3G^  3Bv
     *  js> MatcherList.SPLIT_WIDE.match(f);
     *  AA^  BB^
     *  AA:
     *     1B^  1Gv  2B^  2Gv
     *  BB:
     *     4G^  4Bv  3G^  3Bv
     *  js> try { MatcherList.SPLIT_TALL.match(f); } catch(e) { print(e.javaException); }
     *  net.cscott.sdr.calls.NoMatchException: No match for SPLIT(tall): Can't split center dancer
     */
    static class SplitMatcher extends Matcher {
        private final boolean isWide;
        SplitMatcher(boolean isWide) {
            this.isWide = isWide;
        }
        @Override
        public String getName() {
            return "SPLIT("+(isWide?"wide":"tall")+")";
        }
        @Override
        public FormationMatch match(Formation f) throws NoMatchException {
            int fsize = f.dancers().size();
            if (fsize < 2)
                throw new NoMatchException(getName(),
                                           "Can't split a single dancer");
            if (fsize % 2 != 0)
                throw new NoMatchException(getName(),
                                           "Can't split an odd # of dancers");
            Box bounds = f.bounds();
            boolean splitX = bounds.width().compareTo(bounds.height()) >= 0;
            if (!isWide) splitX = !splitX;
            // split the dancers into two groups.
            Set<Dancer> topLeftHalf = new LinkedHashSet<>();
            Set<Dancer> bottomRightHalf = new LinkedHashSet<>();
            for (Dancer d : f.dancers()) {
                Position p = f.location(d);
                int c = splitX ?
                    p.x.compareTo(Fraction.ZERO) :
                    -p.y.compareTo(Fraction.ZERO);
                if (c == 0)
                    throw new NoMatchException(getName(),
                                               "Can't split center dancer");
                if (c < 0) topLeftHalf.add(d);
                else bottomRightHalf.add(d);
            }
            // make the subformations
            TaggedFormation topLeftF = TaggedFormation.coerce
                (f.select(topLeftHalf).onlySelected().recenter());
            TaggedFormation bottomRightF = TaggedFormation.coerce
                (f.select(bottomRightHalf).onlySelected().recenter());
            Formation meta = splitX ?
                FormationList.COUPLE : FormationList.TANDEM;
            List<Dancer> metaDancers = meta.sortedDancers();
            return new FormationMatch
                (meta, m(p(metaDancers.get(0), topLeftF),
                         p(metaDancers.get(1), bottomRightF)),
                 Collections.<Dancer>emptySet(),
                 Collections.<Dancer>emptySet());
        }
    }

    /** Siamese matcher.  Used in Siamese concept (C1). */
    public static final Matcher SIAMESE =
        GeneralFormationMatcher.makeMatcher(FormationList.COUPLE,
                                             FormationList.TANDEM);

    // matcher combinators
    /**
     * The {@link #OR} function creates a Matcher which matches any one of
     * the given alternatives.
     * @doc.test Diamonds or quarter tag:
     *  js> sel = MatcherList.OR("OR(RH BOX,RH DIAMOND)", MatcherList.RH_BOX, MatcherList.RH_DIAMOND)
     *  OR(RH BOX,RH DIAMOND)
     *  js> sel.match(FormationList.RH_BOX)                                    
     *  AA^
     *  AA:
     *     ^    v
     *     
     *     ^    v
     *   [ph: BEAU,LEADER; ph: BEAU,TRAILER; ph: BEAU,TRAILER; ph: BEAU,LEADER]
     *  js> sel.match(FormationList.RH_DIAMOND)
     *  AA^
     *  AA:
     *       >
     *     
     *     ^    v
     *     
     *       <
     *   [ph: POINT; ph: BEAU,CENTER; ph: BEAU,CENTER; ph: POINT]
     */
    public static Matcher OR(String name, Matcher... alternatives) {
        return OR(name, Arrays.asList(alternatives));
    }
    public static Matcher OR(final String name,
                             final List<Matcher> alternatives) {
        return new Matcher() {
            @Override
            public FormationMatch match(Formation f) throws NoMatchException {
                List<String> reasons = new ArrayList<>(3);
                for (Matcher s : alternatives) {
                    try {
                        return s.match(f);
                    } catch (NoMatchException e) {
                        /* try next matcher */
                        reasons.add(e.target+"("+e.reason+")");
                    }
                }
                // no matches in any matcher
                throw new NoMatchException(name, ListUtils.join(reasons, ", "));
            }
            @Override
            public String getName() { return name; }
        };
    }
    public static Matcher mixed(String name, TaggedFormation... goals) {
        return GeneralFormationMatcher.makeMatcher(name, Arrays.asList(goals));
    }
    public static final ExprFunc<Matcher> _MIXED = new ExprFunc<>() {
        @Override
        public String getName() { return "mixed"; }
        @Override
        public Matcher evaluate(Class<? super Matcher> type,
                                DanceState ds, List<Expr> args)
            throws EvaluationException {
            // parse the argument list as formations
            assert args.size() > 0;
            List<TaggedFormation> goals = new ArrayList<>();
            for (Expr e : args)
                goals.add(e.evaluate(TaggedFormation.class, ds));
            // XXX if args are constant, cache Matcher
            return GeneralFormationMatcher.makeMatcher
                (goals.toArray(new TaggedFormation[goals.size()]));
        }
        @Override
        public boolean isConstant(Class<? super Matcher> type, List<Expr> args){
            for (Expr e : args)
                if (!e.isConstant(TaggedFormation.class))
                    return false;
            return true;
        }
    };
    public static final ExprFunc<Matcher> _OR = new ExprFunc<>(){
        @Override
        public String getName() { return "or"; }
        @Override
        public Matcher evaluate(Class<? super Matcher> type,
                                DanceState ds, List<Expr> args)
            throws EvaluationException {
            List<Matcher> ml = new ArrayList<>(args.size());
            for (Expr alternative : args)
                ml.add(alternative.evaluate(Matcher.class, ds));
            String name = new Expr(getName(), args).toShortString();
            return OR(name, ml);
        }
        @Override
        public boolean isConstant(Class<? super Matcher> type, List<Expr> args){
            for (Expr e : args)
                if (!e.isConstant(Matcher.class))
                    return false;
            return true;
        }
    };
    /**
     * The "condition" matcher allows the introduction of predicates
     * into the match process.
     * @see SelectorList#CONDITION
     *
     * @doc.test Simple math in a matcher.
     *  js> e = net.cscott.sdr.calls.ast.AstNode.valueOf("(Expr condition (Expr equal num (Expr _add num '1 '1) '2))")
     *  (Expr condition (Expr equal num (Expr _add num '1 '1) '2))
     *  js> sel = e.evaluate(net.cscott.sdr.calls.Matcher, null)
     *  ANY
     *  js> e = net.cscott.sdr.calls.ast.AstNode.valueOf("(Expr condition (Expr equal num (Expr _add num '1 '1) '3))")
     *  (Expr condition (Expr equal num (Expr _add num '1 '1) '3))
     *  js> sel = e.evaluate(net.cscott.sdr.calls.Matcher, null)
     *  NONE
     * @doc.test Using the optional second argument.
     *  js> ds = new DanceState(new DanceProgram(Program.C4), Formation.SQUARED_SET); undefined
     *  js> e = net.cscott.sdr.calls.ast.AstNode.valueOf("(Expr condition (Expr equal num (Expr num dancers) '8) 'COUPLE)")
     *  (Expr condition (Expr equal num (Expr num dancers) '8) 'COUPLE)
     *  js> e.evaluate(net.cscott.sdr.calls.Matcher, ds).match(ds.currentFormation())
     *       AAv
     *  
     *  BB>       CC<
     *  
     *       DD^
     *  AA:
     *     3B^  3G^
     *   [3B: BEAU; 3G: BELLE]
     *  BB:
     *     4B^  4G^
     *   [4B: BEAU; 4G: BELLE]
     *  CC:
     *     2B^  2G^
     *   [2B: BEAU; 2G: BELLE]
     *  DD:
     *     1B^  1G^
     *   [1B: BEAU; 1G: BELLE]
     *  js> e = net.cscott.sdr.calls.ast.AstNode.valueOf("(Expr condition (Expr equal num (Expr num dancers) '4) 'COUPLE)")
     *  (Expr condition (Expr equal num (Expr num dancers) '4) 'COUPLE)
     *  js> try { e.evaluate(net.cscott.sdr.calls.Matcher, ds).match(ds.currentFormation()) } catch (e) { print (e.javaException); }
     *  net.cscott.sdr.calls.NoMatchException: No match for NONE: NONE matcher used
     */
    public static ExprFunc<Matcher> _CONDITION = new ExprFunc<>() {
        @Override
        public String getName() { return "condition"; }
        @Override
        public Matcher evaluate(Class<? super Matcher> type,
                                DanceState ds, List<Expr> args)
            throws EvaluationException {
            if (args.size() != 1 && args.size() != 2)
                throw new EvaluationException("Needs one or two arguments");
            boolean b = args.get(0).evaluate(Boolean.class, ds);
            if (!b)
                return NONE;
            if (args.size() > 1)
                return args.get(1).evaluate(Matcher.class, ds);
            return ANY;
        }
        @Override
        public boolean isConstant(Class<? super Matcher> type, List<Expr> args){
            assert args.size() == 1 || args.size() == 2;
            if (!args.get(0).isConstant(Boolean.class))
                return false;
            return args.size() == 1 || args.get(1).isConstant(Matcher.class);
        }
    };

    public static ExprFunc<Matcher> _CENTER =
        new ExprFunc<>() {
        @Override
        public String getName() { return "center"; }
        @Override
        public Matcher evaluate(Class<? super Matcher> type,
                                DanceState ds, List<Expr> args)
            throws EvaluationException {
            assert args.size()==1;
            Fraction n = args.get(0).evaluate(Fraction.class, ds);
            if (n.getDenominator()!=1 || n.compareTo(Fraction.ZERO) <= 0)
                throw new EvaluationException
                     ("Can't match "+n.toProperString()+" dancers");
            return new CenterMatcher(n.intValue());
        }
        @Override
        public boolean isConstant(Class<? super Matcher> type, List<Expr> args){
            assert args.size()==1;
            return args.get(0).isConstant(type);
        }
    };
    public static ExprFunc<Matcher> _ALLOW_UNMATCHED = new ExprFunc<>(){
        @Override
        public String getName() { return "allow unmatched"; }
        @Override
        public Matcher evaluate(Class<? super Matcher> type, DanceState ds,
                List<Expr> args) throws EvaluationException {
            // parse the argument list as formations
            assert args.size() > 0;
            final List<TaggedFormation> goals = new ArrayList<>();
            for (Expr e : args)
                goals.add(e.evaluate(TaggedFormation.class, ds));
            final String name = getName() +
                    "(" + GeneralFormationMatcher.targetName(goals) + ")";
            return new Matcher() {
                @Override
                public String getName() { return name; }
                @Override
                public FormationMatch match(Formation f)
                        throws NoMatchException {
                    return GeneralFormationMatcher.doMatch(f, goals,
                            true/*allow unmatched*/, false);
                }
             };
        }
        @Override
        public boolean isConstant(Class<? super Matcher> type, List<Expr> args){
            for (Expr e : args)
                if (!e.isConstant(Matcher.class))
                    return false;
            return true;
        }
    };
    /**
     * The {@link #_ONLY} matcher takes a selector and a matcher, and
     * matches only the selected dancers: everyone else is left unmatched.
     * The selector sees the {@code DESIGNATED} tag, so
     * {@code only(DESIGNATED, TANDEM)} is "the designated dancers are
     * tandem".
     * <p>The selected dancers are the only ones who can fill a position
     * in the goal formation, so a boy is never tandem with a girl in
     * {@code only(BOY, TANDEM)}.  Every selected dancer must also be in
     * some copy of the goal, unless the matcher is itself
     * {@code allow unmatched(...)}.  That is the difference from
     * {@link #_ALLOW_UNMATCHED}, which lets anyone be left over: the
     * selector says who may be matched, and {@code allow unmatched} says
     * whether all of them have to be.  So {@code only(ALL, m)} is just
     * {@code m}, {@code allow unmatched(m)} is
     * {@code only(ALL, allow unmatched(m))}, and
     * {@code only(BOY, allow unmatched(FACING DANCERS))} is "those boys
     * who are facing another boy".  Narrowing who may be matched can also
     * resolve an ambiguous match: in a 1x3 column, the tandem is
     * ambiguous until only two adjacent dancers may be in it.
     * <p>The unselected dancers are unmatched just like those which
     * {@code allow unmatched} leaves over: in a {@code from:} they stand
     * still while the matched dancers do the call (and are breathed
     * around them), and in a solid concept they dance as individuals.
     * <p>This works by selecting dancers in the formation, so it only
     * works with matchers which respect the selection: those made from
     * formations, and {@code allow unmatched}.  {@link #CENTER_HALF} and
     * the other special matchers match every dancer regardless.  The
     * dancers already selected in the formation (in a "do your part")
     * stay the only ones who can be matched.
     * @doc.test Boys are tandem: the girls are tandem too, but they are
     *  left unmatched:
     *  js> SD = StandardDancer.values(); undefined
     *  js> f = FormationList.RH_COLUMN.mapStd([SD[0],SD[1],SD[2],SD[3]]); undefined
     *  js> f.toStringDiagram("|")
     *  |1B^  1Gv
     *  |
     *  |2B^  2Gv
     *  |
     *  |4G^  4Bv
     *  |
     *  |3G^  3Bv
     *  js> ds = new DanceState(new DanceProgram(Program.C4), f); undefined
     *  js> function only(sel, m) {
     *    >   let e = net.cscott.sdr.calls.ast.AstNode.valueOf(
     *    >           "(Expr only "+sel+" "+m+")");
     *    >   return e.evaluate(Matcher, ds).match(f);
     *    > }
     *  js> only("'BOY", "'TANDEM")
     *       AAv
     *  BB^
     *       CCv
     *  
     *  DD^
     *       EEv
     *  FF^
     *  AA: (unmatched)
     *     1G^
     *  BB:
     *     1B^
     *     
     *     2B^
     *   [1B: LEADER; 2B: TRAILER]
     *  CC: (unmatched)
     *     2G^
     *  DD: (unmatched)
     *     4G^
     *  EE:
     *     3B^
     *     
     *     4B^
     *   [3B: LEADER; 4B: TRAILER]
     *  FF: (unmatched)
     *     3G^
     *  js> // only(ALL, m) is just m
     *  js> only("'ALL", "'TANDEM")
     *  AA^  BBv
     *  
     *  CC^  DDv
     *  AA:
     *     1B^
     *     
     *     2B^
     *   [1B: LEADER; 2B: TRAILER]
     *  BB:
     *     2G^
     *     
     *     1G^
     *   [2G: LEADER; 1G: TRAILER]
     *  CC:
     *     4G^
     *     
     *     3G^
     *   [4G: LEADER; 3G: TRAILER]
     *  DD:
     *     3B^
     *     
     *     4B^
     *   [3B: LEADER; 4B: TRAILER]
     *  js> // every selected dancer must be matched, unless the matcher
     *  js> // allows unmatched dancers
     *  js> try { only("(Expr OR 'BOY 'HEAD)", "'TANDEM") } catch (e) { print (e.javaException); }
     *  net.cscott.sdr.calls.NoMatchException: No match for TANDEM: no matches
     *  js> only("(Expr OR 'BOY 'HEAD)", "(Expr allow unmatched 'TANDEM)")
     *       AAv
     *  BB^
     *       CCv
     *  
     *  DD^
     *       EEv
     *  FF^
     *  AA: (unmatched)
     *     1G^
     *  BB:
     *     1B^
     *     
     *     2B^
     *   [1B: LEADER; 2B: TRAILER]
     *  CC: (unmatched)
     *     2G^
     *  DD: (unmatched)
     *     4G^
     *  EE:
     *     3B^
     *     
     *     4B^
     *   [3B: LEADER; 4B: TRAILER]
     *  FF: (unmatched)
     *     3G^
     */
    public static ExprFunc<Matcher> _ONLY = new ExprFunc<>() {
        @Override
        public String getName() { return "only"; }
        @Override
        public Matcher evaluate(Class<? super Matcher> type,
                                final DanceState ds, List<Expr> args)
            throws EvaluationException {
            if (args.size() != 2)
                throw new EvaluationException("needs two arguments");
            final Selector s = args.get(0).evaluate(Selector.class, ds);
            final Matcher m = args.get(1).evaluate(Matcher.class, ds);
            final String name = getName() + "(" +
                args.get(0).toShortString() + ", " + m.getName() + ")";
            return new Matcher() {
                @Override
                public String getName() { return name; }
                @Override
                public FormationMatch match(Formation f)
                        throws NoMatchException {
                    Set<Dancer> who = new LinkedHashSet<>
                        (s.select(ds.tagDesignated(f)));
                    who.retainAll(f.selectedDancers());
                    return m.match(f.select(who));
                }
            };
        }
        // the selector depends on the designated dancers
        @Override
        public boolean isConstant(Class<? super Matcher> type, List<Expr> args){
            return false;
        }
    };
    /**
     * The {@link #_BREATHED} matcher takes no arguments.  It breathes the
     * formation with {@link Breather#breathe(Formation)} and matches all
     * of it, as {@link #ANY} does, so the rest of the call starts from the
     * breathed formation.  A definition puts {@code from: breathed()}
     * just above the {@code from:} that relies on the breathing.
     * <p>This is a stopgap while {@code from:} moves to breathing the
     * formation less before matching: it keeps the breathing for the
     * calls that rely on it, and may be removed once they no longer do.
     */
    public static ExprFunc<Matcher> _BREATHED = new ExprFunc<Matcher>(){
        @Override
        public String getName() { return "breathed"; }
        @Override
        public Matcher evaluate(Class<? super Matcher> type, DanceState ds,
                List<Expr> args) throws EvaluationException {
            assert args.size() == 0;
            final String name = getName() + "()";
            return new Matcher() {
                @Override
                public String getName() { return name; }
                @Override
                public FormationMatch match(Formation f)
                        throws NoMatchException {
                    return ANY.match(Breather.breathe(f));
                }
             };
        }
    };
    /**
     * The {@link #_USE_PHANTOMS} matcher works on a formation, matching to
     * spots.  We can recognize ends of a wave as O spots, for example.
     * @doc.test
     *  js> ds = new DanceState(new DanceProgram(Program.C4), Formation.SQUARED_SET); undefined;
     *  js> e = net.cscott.sdr.calls.ast.AstNode.valueOf(
     *    >     "(Expr use phantoms '4x4)");
     *  (Expr use phantoms '4 x4)
     *  js> sel = e.evaluate(net.cscott.sdr.calls.Matcher, ds);
     *  use phantoms(4x4)
     *  js> sel.match(ds.currentFormation());
     *  AA^
     *  AA:
     *       +  3Gv  3Bv    +
     *     
     *     4B>    +    +  2G<
     *     
     *     4G>    +    +  2B<
     *     
     *       +  1B^  1G^    +
     *   [ph inserted: NONCORPOREAL; ph inserted: NONCORPOREAL; ph inserted: NONCORPOREAL; ph inserted: NONCORPOREAL; ph inserted: NONCORPOREAL; ph inserted: NONCORPOREAL; ph inserted: NONCORPOREAL; ph inserted: NONCORPOREAL]
     */
    public static ExprFunc<Matcher> _USE_PHANTOMS = new ExprFunc<>(){
        @Override
        public String getName() { return "use phantoms"; }
        @Override
        public Matcher evaluate(Class<? super Matcher> type, DanceState ds,
                List<Expr> args) throws EvaluationException {
            // parse the argument list as formations
            assert args.size() > 0;
            final List<TaggedFormation> goals = new ArrayList<>();
            for (Expr e : args)
                goals.add(e.evaluate(TaggedFormation.class, ds));
            final String name = getName() +
                    "(" + GeneralFormationMatcher.targetName(goals) + ")";
            return new Matcher() {
                @Override
                public String getName() { return name; }
                @Override
                public FormationMatch match(Formation f)
                        throws NoMatchException {
                    return GeneralFormationMatcher.doMatch(f, goals,
                        false, true/*use phantoms*/);
                }
             };
        }
        @Override
        public boolean isConstant(Class<? super Matcher> type, List<Expr> args){
            for (Expr e : args)
                if (!e.isConstant(Matcher.class))
                    return false;
            return true;
        }
    };
    /**
     * "Not grand" matcher means means don't allow matches whose bounds
     *  include the origin unless total # of dancers is 4 or less.  This is
     *  used in definition of 'remake', etc.
     *
     * @doc.test LH miniwaves in RH tidal wave:
     *  js> e = net.cscott.sdr.calls.ast.AstNode.valueOf("(Expr not grand (Expr allow unmatched 'LH MINIWAVE))")
     *  (Expr not grand (Expr allow unmatched 'LH MINIWAVE))
     *  js> sel = e.evaluate(net.cscott.sdr.calls.Matcher, null)
     *  not grand(allow unmatched(LH MINIWAVE))
     *  js> SD = StandardDancer.values(); undefined
     *  js> f = FormationList.RH_TIDAL_WAVE.mapStd([SD[0],SD[1],SD[2],SD[3]]) ; f.toStringDiagram()
     *  1B^  1Gv  2B^  2Gv  4G^  4Bv  3G^  3Bv
     *  js> sel.match(f)
     *  AA^  BB^  CCv  DD^  EEv  FFv
     *  AA: (unmatched)
     *     1B^
     *  BB:
     *     1Gv  2B^
     *   [1G: BELLE; 2B: BELLE]
     *  CC: (unmatched)
     *     2G^
     *  DD: (unmatched)
     *     4G^
     *  EE:
     *     3Gv  4B^
     *   [3G: BELLE; 4B: BELLE]
     *  FF: (unmatched)
     *     3B^
     */
    public static ExprFunc<Matcher> _NOT_GRAND = new ExprFunc<>() {
        @Override
        public String getName() { return "not grand"; }
        @Override
        public Matcher evaluate(Class<? super Matcher> type, DanceState ds,
                List<Expr> args)
                throws net.cscott.sdr.calls.ExprFunc.EvaluationException {
            assert args.size()==1;
            final Matcher m = args.get(0).evaluate(Matcher.class, ds);
            return new Matcher() {
                @Override
                public String getName() {
                    return "not grand("+m.getName()+")";
                }
                @Override
                public FormationMatch match(Formation f)
                        throws NoMatchException {
                    FormationMatch fm = m.match(f);
                    if (f.dancers().size() <= 4) { return fm; }
                    // find match at the origin (if any) and replace it
                    // with unmatched dancers
                    Dancer centerDancer = null;
                    for (Dancer d: fm.meta.dancers()) {
                        Position p = fm.meta.location(d);
                        if (p.x.equals(Fraction.ZERO) &&
                            p.y.equals(Fraction.ZERO)) {
                            centerDancer = d;
                            break;
                        }
                    }
                    if (centerDancer == null) { return fm; }
                    // if the match at the origin is the only one, nothing
                    // is left once we unmatch it
                    if (fm.matches.size() - fm.unmatched.size() == 1)
                        throw new NoMatchException(getName(), "only grand");
                    Formation centerFormation = fm.matches.get(centerDancer);
                    // okay, we have a match at the origin which we need
                    // to unmatch to enforce "not grand"
                    // 1. make new unmatched dancer set
                    Set<Dancer> nUnmatched =
                            new LinkedHashSet<>(fm.unmatched);
                    // 2. make new single dancer phantoms
                    Map<Dancer,Dancer> nPhantoms =
                            new LinkedHashMap<>
                                (centerFormation.dancers().size());
                    for (Dancer d : centerFormation.dancers())
                        nPhantoms.put(d, new PhantomDancer());
                    Formation nCenter = centerFormation.map(nPhantoms);
                    nUnmatched.addAll(nPhantoms.values());
                    // 3. make new "matches" map, with new phantoms mapped to
                    //    new single dancer formations
                    Map<Dancer, TaggedFormation> nMatches =
                            new LinkedHashMap<>(fm.matches);
                    nMatches.remove(centerDancer);
                    for (Dancer d : centerFormation.dancers()) {
                        nMatches.put(nPhantoms.get(d),
                                     FormationList.SINGLE_DANCER.map(d));
                    }
                    // 4. create a new meta formation.
                    Map<Dancer,Formation> insertMap =
                            new LinkedHashMap<>();
                    for (Dancer d : fm.meta.dancers()) {
                        insertMap.put(d, (d==centerDancer) ? nCenter :
                                         FormationList.SINGLE_DANCER.map(d));
                    }
                    Formation nMeta = Breather.insert(fm.meta, insertMap);
                    FormationMatch result =
                        new FormationMatch(nMeta, nMatches, nUnmatched,
                                           Collections.<Dancer>emptySet());
                    return result;
                }
            };
        }
        @Override
        public boolean isConstant(Class<? super Matcher> type, List<Expr> args){
            assert args.size()==1;
            return args.get(0).isConstant(type);
        }
    };

    /** Parse names of {@link Matcher} combination functions. */
    public static ExprFunc<Matcher> valueOf(String s) {
        s = s.toLowerCase().replace('_',' ').intern();
        if (s == _MIXED.getName())
            return _MIXED;
        if (s == _OR.getName())
            return _OR;
        if (s == _CONDITION.getName())
            return _CONDITION;
        if (s == _CENTER.getName())
            return _CENTER;
        if (s == _ALLOW_UNMATCHED.getName())
            return _ALLOW_UNMATCHED;
        if (s == _ONLY.getName())
            return _ONLY;
        if (s == _BREATHED.getName())
            return _BREATHED;
        if (s == _USE_PHANTOMS.getName())
            return _USE_PHANTOMS;
        if (s == _NOT_GRAND.getName())
            return _NOT_GRAND;
        throw new IllegalArgumentException("No such Matcher function: "+s);
    }
    // unimplemented matchers
    /** Stub for not-yet-implemented {@link Matcher}s. */
    private static final Matcher _STUB_ = new Matcher() {
        @Override
        public FormationMatch match(Formation f) throws NoMatchException {
            throw new NoMatchException(f.toString(), "Unimplemented");
        }
        @Override
        public String getName() { return "*STUB*"; }
    };
    public static final Matcher LH_3_AND_1 = _STUB_;
    public static final Matcher LH_SPLIT_3_AND_1 = _STUB_;
    public static final Matcher RH_3_AND_1 = _STUB_;
    public static final Matcher RH_SPLIT_3_AND_1 = _STUB_;
}
