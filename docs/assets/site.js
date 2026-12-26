// The listings, bytecode comparison and guide links also work without scripts.
for (const listing of document.querySelectorAll('.listing')) {
  const block = listing.querySelector('pre')
  // Keep wrapped commands distinguishable from the next command on small screens.
  if (listing.closest('.guide')) {
    const code = block.querySelector('code')
    const lines = code.textContent.split('\n')
    code.replaceChildren()
    lines.forEach((text, index) => {
      if (index) code.append('\n')
      if (!text) return
      const line = document.createElement('span')
      line.className = 'line'
      const indent = text.length - text.trimStart().length
      if (indent) line.style.setProperty('--indent', Math.min(indent + 2, 10) + 'ch')
      line.textContent = text
      code.append(line)
    })
  }
  const copy = document.createElement('button')
  copy.className = 'copy'
  copy.type = 'button'
  copy.textContent = 'Copy'
  copy.setAttribute('aria-live', 'polite')
  listing.querySelector('figcaption').append(copy)
  let timer
  copy.addEventListener('click', async () => {
    try {
      await navigator.clipboard.writeText(block.textContent)
      copy.textContent = 'Copied'
    } catch {
      const selection = window.getSelection()
      const range = document.createRange()
      range.selectNodeContents(block)
      selection.removeAllRanges()
      selection.addRange(range)
      copy.textContent = 'Selected'
    }
    clearTimeout(timer)
    timer = setTimeout(() => { copy.textContent = 'Copy' }, 1800)
  })
}

function revealTarget() {
  const target = document.getElementById(location.hash.slice(1))
  const disclosure = target?.closest('details')
  if (disclosure && !disclosure.open) {
    disclosure.open = true
    target.scrollIntoView()
  }
}
window.addEventListener('hashchange', revealTarget)
revealTarget()

const toc = document.querySelector('.toc')
if (toc) {
  const toggle = document.createElement('button')
  toggle.className = 'toc-toggle'
  toggle.type = 'button'
  toggle.textContent = 'In this guide'
  toggle.setAttribute('aria-controls', toc.id)
  toggle.setAttribute('aria-expanded', 'false')
  toc.before(toggle)
  toggle.addEventListener('click', () => {
    toggle.setAttribute('aria-expanded', toggle.getAttribute('aria-expanded') !== 'true')
  })
  toc.addEventListener('click', event => {
    if (event.target.closest('a')) toggle.setAttribute('aria-expanded', 'false')
  })

  const entries = Array.from(toc.querySelectorAll('a'), link => ({
    link, heading: document.getElementById(link.hash.slice(1))
  }))
  let active
  function markSection() {
    let current = entries[0]
    for (const entry of entries) {
      if (entry.heading.getBoundingClientRect().top <= 90) current = entry
    }
    if (window.innerHeight + window.scrollY >= document.documentElement.scrollHeight - 2) {
      current = entries[entries.length - 1]
    }
    if (active === current) return
    active?.link.removeAttribute('aria-current')
    current.link.setAttribute('aria-current', 'location')
    active = current
  }
  window.addEventListener('scroll', markSection, {passive: true})
  window.addEventListener('resize', markSection)
  document.fonts.ready.then(markSection)
}
