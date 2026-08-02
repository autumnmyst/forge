/*
 * Forge: Play Magic: the Gathering.
 * Copyright (C) 2011  Nate
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see <http://www.gnu.org/licenses/>.
 */
package forge.screens.match.views;

import java.awt.Color;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.Point;
import java.awt.BasicStroke;
import java.awt.Stroke;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.image.BufferedImage;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import javax.swing.JCheckBoxMenuItem;
import javax.swing.JComponent;
import javax.swing.JMenuItem;
import javax.swing.JPopupMenu;
import javax.swing.ScrollPaneConstants;
import javax.swing.SwingUtilities;
import javax.swing.border.EmptyBorder;

import forge.CachedCardImage;
import forge.game.GameView;
import forge.game.card.CardView.CardStateView;
import forge.game.player.PlayerView;
import forge.game.spellability.StackItemView;
import forge.gamemodes.match.YieldUpdate;
import forge.gui.card.CardDetailUtil;
import forge.gui.card.CardDetailUtil.DetailColors;
import forge.gui.framework.DragCell;
import forge.gui.framework.DragTab;
import forge.gui.framework.EDocID;
import forge.gui.framework.IVDoc;
import forge.interfaces.IGameController;
import forge.player.AutoYieldStore.TriggerDecision;
import forge.screens.match.controllers.CDock.ArcState;
import forge.screens.match.animation.MatchAnimator;
import forge.screens.match.controllers.CStack;
import forge.toolbox.FMouseAdapter;
import forge.toolbox.FScrollPanel;
import forge.toolbox.FSkin;
import forge.toolbox.FSkin.SkinnedTextArea;
import forge.util.Localizer;
import forge.util.collect.FCollectionView;
import net.miginfocom.swing.MigLayout;

/**
 * Assembles Swing components of stack report.
 *
 * <br><br><i>(V at beginning of class name denotes a view class.)</i>
 */
public class VStack implements IVDoc<CStack> {

    // Fields used with interface IVDoc
    private DragCell parentCell;
    private final DragTab tab = new DragTab(Localizer.getInstance().getMessage("lblStack"));

    // Top-level containers
    private final FScrollPanel scroller = new FScrollPanel(new MigLayout("insets 0, gap 0, wrap"), true,
            ScrollPaneConstants.VERTICAL_SCROLLBAR_AS_NEEDED, ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER);

    // Other fields
    private final AbilityMenu abilityMenu = new AbilityMenu();

    // dashed outline of a stack entry that can be picked as a target; a picked entry gets a solid red one
    private static final Color SELECTABLE_COLOR = new Color(255, 215, 0);

    private StackInstanceTextArea hoveredItem;

    public StackInstanceTextArea getHoveredItem() {
        return hoveredItem;
    }

    private final CStack controller;
    public VStack(final CStack controller) {
        this.controller = controller;
    }

    @Override
    public void populate() {
        parentCell.getBody().setLayout(new MigLayout("insets 3px, gap 0"));
        parentCell.getBody().add(scroller, "grow, push");
    }

    @Override
    public void setParentCell(final DragCell cell0) {
        parentCell = cell0;
    }

    @Override
    public DragCell getParentCell() {
        return parentCell;
    }

    /**
     * The area entries are listed in, so an animation can aim at the top of the stack -
     * which is where the next one will appear.
     */
    public JComponent getScroller() {
        return scroller;
    }

    @Override
    public EDocID getDocumentID() {
        return EDocID.REPORT_STACK;
    }

    @Override
    public DragTab getTabLabel() {
        return tab;
    }

    @Override
    public CStack getLayoutControl() {
        return controller;
    }

    public void updateStack() {
        final GameView model = controller.getMatchUI().getGameView();

        if (model == null) {
            return;
        }

        final FCollectionView<StackItemView> items = model.getStack();

        // What is drawn is the stack as the animations have told it so far: an entry
        // appears when its trail lands and stays until its resolution has played, however
        // long ago the game itself finished with it. The live list is still the source -
        // the animator only decides which of it is ready to be seen and what is not
        // finished being seen - so the display can lag the stack but never contradict it.
        final Iterable<StackItemView> live = controller.getMatchUI().isNetGame()
                ? items.threadSafeIterable() : items;
        final MatchAnimator animator = controller.getMatchUI().getAnimator();
        final List<StackItemView> visible;
        if (animator == null) {
            visible = new ArrayList<>();
            for (final StackItemView item : live) {
                visible.add(item);
            }
        } else {
            visible = animator.displayStack(live);
        }

        tab.setText(Localizer.getInstance().getMessage("lblStack") + " : " + visible.size());

        // No need to update the rest unless it's showing
        if (parentCell == null || !parentCell.getSelected().equals(this)) { return; }

        // An entry arriving or leaving refreshes the list, and so does every game update
        // that touches the stack at all - so most refreshes ask for exactly what is already
        // drawn. Rebuilding for those is what made a busy stack flicker: each row was a new
        // component whose card image had to be fetched again, so the whole list blinked
        // through a frame of empty rows every time anything happened.
        final List<String> signature = new ArrayList<>(visible.size());
        for (final StackItemView item : visible) {
            signature.add(item.getId() + "|" + textFor(item));
        }
        if (signature.equals(shownSignature)) {
            return;
        }
        shownSignature = signature;

        // Rows are kept and reused, so an entry that is merely moving down the list as the
        // ones above it resolve keeps the image it has already loaded.
        final Map<Integer, StackInstanceTextArea> reusable = new HashMap<>(rows);
        rows.clear();
        hoveredItem = null;
        scroller.removeAll();

        boolean isFirst = true;
        for (final StackItemView item : visible) {
            final String text = textFor(item);
            StackInstanceTextArea tar = reusable.get(item.getId());
            if (tar == null || !text.equals(tar.getText())) {
                tar = new StackInstanceTextArea(item, text);
            } else {
                // Same entry, freshly read: keep the row, take the new view.
                tar.retarget(item);
            }
            rows.put(item.getId(), tar);

            scroller.add(tar, "pushx, growx" + (isFirst ? "" : ", gaptop 2px"));

            if (isFirst) {
                isFirst = false;
                hoveredItem = tar;
                //update the Card Picture/Detail when the spell is added to the stack
                if (item.getId() != shownTopId) {
                    shownTopId = item.getId();
                    controller.getMatchUI().setCard(item.getSourceCard());
                }
            }
        }
        if (visible.isEmpty()) {
            shownTopId = -1;
        }

        scroller.revalidate();
        scroller.repaint();

        SwingUtilities.invokeLater(scroller::scrollToTop);
    }

    /** Repaints the entries, for when a stack target was marked, picked or unmarked (the outline is painted per entry). */
    public void repaintSelection() {
        scroller.repaint();
    }

    /** Rows currently in the list, by entry id, so a refresh can reuse rather than rebuild. */
    private final Map<Integer, StackInstanceTextArea> rows = new HashMap<>();
    /** What the list was last built from; an identical refresh does nothing at all. */
    private List<String> shownSignature = new ArrayList<>();
    /** Top entry the card detail was last pointed at, so it is not re-set every refresh. */
    private int shownTopId = -1;

    /**
     * The row an entry is drawn in, so an animation can aim at the entry itself rather
     * than at the top of the list. Null once the entry is no longer displayed.
     */
    public JComponent getRow(final int itemId) {
        final StackInstanceTextArea row = rows.get(itemId);
        return row != null && row.getParent() != null ? row : null;
    }

    private String textFor(final StackItemView item) {
        return (item.isOptionalTrigger() && controller.getMatchUI().isLocalPlayer(item.getActivatingPlayer())
                ? "(OPTIONAL) " : "") + item.getText();
    }

    @SuppressWarnings("serial")
    public class StackInstanceTextArea extends SkinnedTextArea {
        public static final int PADDING = 3;
        public static final int CARD_WIDTH = 50;
        public static final int CARD_HEIGHT = 70;//Math.round((float)CARD_WIDTH * CardPanel.ASPECT_RATIO);

        private StackItemView item;
        private final CachedCardImage cachedImage;

        public StackItemView getItem() {
            return item;
        }

        /**
         * Point a reused row at the current reading of the same entry.
         * <p>
         * The stack is re-read from the game on every refresh, so the view object for an
         * entry is replaced even when nothing about it has changed. The row only survives
         * when its text is identical, but the menu and the targeting arcs should still be
         * working from the live object rather than the one this row was built with.
         */
        void retarget(final StackItemView item0) {
            item = item0;
        }

        @Override
        public Point getLocationOnScreen() {
            try {
                return super.getLocationOnScreen();
            } catch (final Exception e) {
                //suppress exception that can occur if stack hidden while over an item
                if (hoveredItem == this) {
                    hoveredItem = null; //reset this if this happens
                }
                return null;
            }
        }

        public StackInstanceTextArea(final StackItemView item0, final String txt) {
            item = item0;

            setText(txt);
            setOpaque(true);
            setBorder(new EmptyBorder(PADDING, CARD_WIDTH + 2 * PADDING, PADDING, PADDING));
            setFocusable(false);
            setEditable(false);
            setLineWrap(true);
            setFont(FSkin.getFont());
            setWrapStyleWord(true);
            setMinimumSize(new Dimension(CARD_WIDTH + 2 * PADDING, CARD_HEIGHT + 2 * PADDING));
            // Which row the arcs are drawn from is settled by the caller once the list is
            // built, because a row that was reused rather than constructed never gets here.

            addMouseListener(new MouseAdapter() {
                @Override
                public void mouseEntered(final MouseEvent e) {
                    if (controller.getMatchUI().getCDock().getArcState() == ArcState.MOUSEOVER)	{
                        hoveredItem = StackInstanceTextArea.this;
                    }
                    controller.getMatchUI().setCard(item.getSourceCard());

                }

                @Override
                public void mouseExited(final MouseEvent e) {
                    if (controller.getMatchUI().getCDock().getArcState() == ArcState.MOUSEOVER)	{
                        if (hoveredItem == StackInstanceTextArea.this) {
                            hoveredItem = null;
                        }
                    }
                }
                
                @Override
                public void mouseClicked(final MouseEvent e) {
                    if (controller.getMatchUI().getCDock().getArcState() == ArcState.ON) {
                        if (hoveredItem == StackInstanceTextArea.this) {
                            hoveredItem = null;
                        }
                        else
                        {
                            hoveredItem = StackInstanceTextArea.this;
                            controller.getMatchUI().setCard(item.getSourceCard());
                        }
                    }
                }
            });

            addMouseListener(new FMouseAdapter() {
                @Override
                public void onLeftClick(final MouseEvent e) {
                    if (controller.getMatchUI().isSelectable(item)) { // a stack target is being chosen: a click picks (or unpicks) it
                        controller.getMatchUI().pickStackItem(item);
                        return;
                    }
                    onClick(e);
                }
                @Override
                public void onRightClick(final MouseEvent e) {
                    onClick(e);
                }
                private void onClick(final MouseEvent e) {
                    abilityMenu.setStackInstance(item);
                    boolean hasVisibleItem = false;
                    for (Component c : abilityMenu.getComponents()) {
                        if (c.isVisible()) {
                            hasVisibleItem = true;
                            break;
                        }
                    }
                    if (!hasVisibleItem) {
                        return;
                    }
                    abilityMenu.show(e.getComponent(), e.getX(), e.getY());
                }
            });

            // TODO: A hacky workaround is currently used to make the game not leak the color information for Morph cards.
            final CardStateView curState = item.getSourceCard().getCurrentState();
            final boolean isFaceDown = item.getSourceCard().isFaceDown();
            final DetailColors color = isFaceDown ? CardDetailUtil.DetailColors.FACE_DOWN : CardDetailUtil.getBorderColor(curState, true); // otherwise doesn't work correctly for face down Morphs
            setBackground(new Color(color.r, color.g, color.b));
            setForeground(FSkin.getHighContrastColor(getBackground()));
            
            this.cachedImage = new CachedCardImage(item.getSourceCard(), controller.getMatchUI().getImageViewers(item.getSourceCard()), CARD_WIDTH, CARD_HEIGHT) {
                @Override
                public void onImageFetched() {
                    repaint();
                }
            };
        }

        @Override
        public void paintComponent(final Graphics g) {
            super.paintComponent(g);

            final Graphics2D g2d = (Graphics2D) g;

            //draw image for source card
            final BufferedImage img = cachedImage.getImage();
            if (img != null) {
                g2d.drawImage(img, null, PADDING, PADDING);
            }

            //outline the entry while it can be picked as a target, and once it is picked
            final boolean picked = controller.getMatchUI().isHighlighted(item);
            if (picked || controller.getMatchUI().isSelectable(item)) {
                final Stroke oldStroke = g2d.getStroke();
                g2d.setColor(picked ? Color.RED : SELECTABLE_COLOR);
                g2d.setStroke(picked ? new BasicStroke(3f)
                        : new BasicStroke(3f, BasicStroke.CAP_BUTT, BasicStroke.JOIN_MITER, 10f, new float[] {8f, 6f}, 0f));
                g2d.drawRect(1, 1, getWidth() - 3, getHeight() - 3);
                g2d.setStroke(oldStroke);
            }
        }
    }

    //========= Custom class handling

    private final class AbilityMenu extends JPopupMenu {
        private static final long serialVersionUID = 1548494191627807962L;
        private final JCheckBoxMenuItem jmiAutoYield;
        private final JCheckBoxMenuItem jmiAlwaysYes;
        private final JCheckBoxMenuItem jmiAlwaysNo;
        private final JMenuItem jmiYieldToStack;
        private final JMenuItem jmiYieldToEntireStack;
        private String yieldKey = "";
        private boolean abilityScope;

        public AbilityMenu(){
            jmiAutoYield = new JCheckBoxMenuItem(Localizer.getInstance().getMessage("cbpAutoYieldMode"));
            jmiAutoYield.addActionListener(arg0 -> {
                final boolean autoYield = controller.getMatchUI().getGameController().shouldAutoYield(yieldKey);
                controller.getMatchUI().getGameController().setShouldAutoYield(yieldKey, !autoYield, abilityScope);
            });
            add(jmiAutoYield);

            jmiAlwaysYes = new JCheckBoxMenuItem(Localizer.getInstance().getMessage("lblAlwaysYes"));
            jmiAlwaysYes.addActionListener(arg0 -> {
                if (yieldKey.isEmpty()) return;
                IGameController gc = controller.getMatchUI().getGameController();
                TriggerDecision next = gc.getTriggerDecision(yieldKey) == TriggerDecision.ACCEPT ? TriggerDecision.ASK : TriggerDecision.ACCEPT;
                gc.setTriggerDecision(yieldKey, next, abilityScope);
            });
            add(jmiAlwaysYes);

            jmiAlwaysNo = new JCheckBoxMenuItem(Localizer.getInstance().getMessage("lblAlwaysNo"));
            jmiAlwaysNo.addActionListener(arg0 -> {
                if (yieldKey.isEmpty()) return;
                IGameController gc = controller.getMatchUI().getGameController();
                TriggerDecision next = gc.getTriggerDecision(yieldKey) == TriggerDecision.DECLINE ? TriggerDecision.ASK : TriggerDecision.DECLINE;
                gc.setTriggerDecision(yieldKey, next, abilityScope);
            });
            add(jmiAlwaysNo);

            jmiYieldToStack = new JMenuItem(Localizer.getInstance().getMessage("lblYieldToStack"));
            jmiYieldToStack.addActionListener(arg0 -> {
                final PlayerView local = controller.getMatchUI().getCurrentPlayer();
                if (local == null) return;
                controller.getMatchUI().getGameController().sendYieldUpdate(new YieldUpdate.StackYield(local, true, true));
            });
            add(jmiYieldToStack);

            jmiYieldToEntireStack = new JMenuItem(Localizer.getInstance().getMessage("lblYieldToEntireStack"));
            jmiYieldToEntireStack.addActionListener(arg0 -> {
                final PlayerView local = controller.getMatchUI().getCurrentPlayer();
                if (local == null) return;
                controller.getMatchUI().getGameController().sendYieldUpdate(new YieldUpdate.StackYield(local, true, false));
            });
            add(jmiYieldToEntireStack);
        }

        public void setStackInstance(final StackItemView item0) {
            yieldKey = item0.getKey();
            abilityScope = controller.getMatchUI().getGameController().getYieldController().isAbilityScope();

            jmiAutoYield.setVisible(item0.isAbility());
            jmiAutoYield.setSelected(item0.isAbility()
                    && controller.getMatchUI().getGameController().shouldAutoYield(yieldKey));

            if (item0.isOptionalTrigger() && controller.getMatchUI().isLocalPlayer(item0.getActivatingPlayer()) && !yieldKey.isEmpty()) {
                TriggerDecision decision = controller.getMatchUI().getGameController().getTriggerDecision(yieldKey);
                jmiAlwaysYes.setSelected(decision == TriggerDecision.ACCEPT);
                jmiAlwaysNo.setSelected(decision == TriggerDecision.DECLINE);
                jmiAlwaysYes.setVisible(true);
                jmiAlwaysNo.setVisible(true);
            } else {
                jmiAlwaysYes.setVisible(false);
                jmiAlwaysNo.setVisible(false);
            }
        }
    }
}
