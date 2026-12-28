"""Focused checks for title detail pages in the packaged Android TV assets."""
def check_details(page):
    page.evaluate("""()=>{const prev=call;
        call=(op,a)=>{
            if(op==='meta'){
                const item={id:a.id,type:a.type,name:'Condensed details',releaseInfo:'2024–',imdbRating:'8.1',
                    genres:['Drama','Mystery','Comedy'],runtime:a.type==='series'?45:'104 min',
                    cast:[{name:'Fixture performer',personId:2}],moreLikeThis:[{id:'rec',name:'Another title',type:a.type}],
                    description:a.type==='series'?'The original provider synopsis remains readable. '.repeat(42):'A short movie description.'};
                if(a.type==='series')item.videos=[
                    {id:'first',season:1,episode:1,title:'Pilot',runtime:41,released:'2024-03-05',thumbnail:'https://fixture.test/wide',overview:'The pilot summary.'},
                    {id:'second',season:1,episode:2,title:'Follow-up',runtime:47,released:'2024-03-12',description:'The second summary.',thumbnail:'https://fixture.test/wide'},
                    {id:'third',season:2,episode:1,title:'Published without a summary'}
                ];
                return Promise.resolve(item);
            }
            if(op==='enrich')return Promise.resolve({});
            if(op==='matchedSources')return Promise.resolve({items:[]});
            if(op==='traktRecord')return Promise.resolve(true);
            return prev(op,a);
        };
        write('progress:series|case309|second',{finished:true,position:120000,duration:120000});
        openPage('Details',{item:{id:'case309',type:'series',name:'Series'}},true);
    }""")
    page.wait_for_selector('.episodeRow')
    facts=page.locator('.detailFacts')
    assert all(x in facts.inner_text() for x in ['2024 – Present','45 min','Drama, Mystery, Comedy'])
    assert facts.evaluate("e=>getComputedStyle(e).whiteSpace==='nowrap'")
    plot=page.locator('.titleSynopsis p')
    toggle=page.locator('.titleSynopsis button')
    assert plot.evaluate("e=>e.clientHeight<=3*parseFloat(getComputedStyle(e).lineHeight)+1 && e.scrollHeight>e.clientHeight")
    toggle.focus()
    page.keyboard.press('Enter')
    assert page.locator('#dialog p').inner_text()==plot.inner_text()
    page.get_by_role('button',name='Close',exact=True).click()
    assert toggle.is_focused() if hasattr(toggle,'is_focused') else toggle.evaluate('e=>e===document.activeElement')
    row=page.locator('.episodeRow').first
    assert all(x in row.inner_text() for x in ['E1','Pilot','41 min','Mar 5, 2024'])
    assert row.locator('.episodeSummary').inner_text()=='The pilot summary.'
    assert row.locator('.episodeSummary').get_attribute('aria-hidden')=='true'
    assert row.locator('img').evaluate("e=>getComputedStyle(e).filter.startsWith('blur(')")
    assert page.locator('.episodeRow').nth(1).locator('.episodeStatus').inner_text()=='✓ Watched'
    assert page.locator('.episodeRow').nth(1).locator('img').evaluate("e=>getComputedStyle(e).filter==='none'")
    row.locator('.itemline').focus()
    page.keyboard.press('ArrowRight')
    assert page.locator('.episodeRow').nth(1).locator('.itemline').evaluate('e=>e===document.activeElement')
    page.keyboard.press('ArrowLeft')
    page.keyboard.press('ArrowDown')
    assert row.locator('.spoilerToggle').evaluate("e=>e===document.activeElement")
    page.keyboard.press('Enter')
    assert not row.locator('.episodeSummary').get_attribute('aria-hidden')
    assert row.locator('img').evaluate("e=>getComputedStyle(e).filter==='none'")
    assert page.locator('.episodeRow .spoilerToggle').count()==1
    page.get_by_role('button',name='Season',exact=True).click()
    page.get_by_role('button',name='Season 2',exact=True).click()
    assert 'Published without a summary' in row.inner_text()
    assert row.locator('.episodeSummary,.spoilerToggle,.episodeThumb').count()==0
    assert 'min' not in row.inner_text() and '2024' not in row.inner_text()
    assert page.locator('#main h2').all_text_contents()==['Episodes','More Like This']
    page.evaluate("()=>openPage('Details',{item:{id:'case309film',type:'movie',name:'Film'}},true)")
    page.wait_for_function("()=>main.querySelector('.titleSynopsis p').textContent==='A short movie description.'")
    assert not toggle.is_visible()
    assert '104 min' in facts.inner_text()
    assert page.locator('#main h2').all_text_contents()==['More Like This']
    for label in ['Watch Now','Choose Source','Favorite','Mark watched']:
        assert page.locator('#main .actions').first.get_by_text(label,exact=False).count()
    print('PASS movie and series details, two-line synopsis and complete description dialog, compact metadata, playback actions, sideways episode navigation, two seasons, watched and unwatched artwork and summaries, remote reveal, and missing metadata.')
