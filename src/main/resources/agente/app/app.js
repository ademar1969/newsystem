/* App de Vendas - celular. Fala com o agente do sistema (mesmo endereco que serviu esta pagina). */
(function () {
  'use strict';

  // ------------------------------------------------------------------ estado
  var S = { token: '', usuario: '', admin: false, empresa: '', formas: [], enviarEmailPadrao: true,
            naturezas: [], naturezaPadrao: '', natureza: '',
            cliente: null, carrinho: [], forma: '', obs: '' };
  var poll = null;
  // 1.21.0: aberto dentro do Painel de Gestao (/app/loja/FILIAL/): entra sem senha (o Painel ja conferiu o administrador)
  // e pode imprimir o DANFE em outra loja da empresa (ex.: na matriz)
  var PAINEL = /^\/app\/loja\/\d+\//.test(location.pathname);
  var LOJA_ATUAL = PAINEL ? parseInt(location.pathname.split('/')[3], 10) : 0;

  // 1.11.0: cada loja (endereco) guarda a sua sessao (na nuvem varias lojas usam o mesmo site)
  var PREF = location.pathname.replace(/[^/]*$/, '') === '/' ? '' : location.pathname.replace(/[^/]*$/, '');
  function guardar(k, v) { k = PREF + k; try { if (v == null) localStorage.removeItem(k); else localStorage.setItem(k, v); } catch (e) {} }
  function lerGuardado(k) { k = PREF + k; try { return localStorage.getItem(k); } catch (e) { return null; } }

  (function restaurar() {
    try {
      var s = JSON.parse(lerGuardado('appvendas.sessao') || 'null');
      if (s && s.token) { S.token = s.token; S.usuario = s.usuario; S.admin = !!s.admin; S.empresa = s.empresa || '';
        S.formas = s.formas || []; S.enviarEmailPadrao = s.enviarEmailPadrao !== false;
        S.naturezas = s.naturezas || []; S.naturezaPadrao = s.naturezaPadrao || ''; }
    } catch (e) {}
  })();

  // ------------------------------------------------------------------ utilidades
  var $ = function (id) { return document.getElementById(id); };
  function esc(s) { return String(s == null ? '' : s).replace(/[&<>"']/g, function (c) {
    return { '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;' }[c]; }); }
  function dig(s) { return String(s || '').replace(/\D/g, ''); }
  function moeda(v) { var n = Number(v || 0); return 'R$ ' + n.toFixed(2).replace('.', ',').replace(/\B(?=(\d{3})+(?!\d))/g, '.'); }
  function qtdTxt(v) { var n = Number(v || 0); return (Math.round(n * 1000) / 1000).toString().replace('.', ','); }
  // 1.23.0: equipamento controlado (chopeira): unidades livres e em cliente
  function textoEquipamento(eq, lista) {
    if (!eq) return '';
    var h = '<div class="s" style="color:var(--azul, #1565c0)">Equipamento: <b>' + eq.disponiveis + ' livre' + (eq.disponiveis === 1 ? '' : 's') +
      '</b> - <b>' + eq.emCliente + ' em cliente</b>' +
      (eq.comEsteCliente ? ' - <b style="color:var(--vermelho)">' + eq.comEsteCliente + ' ja com este cliente</b>' : '') + '</div>';
    if (lista && eq.unidadesEmCliente && eq.unidadesEmCliente.length) {
      var u = eq.unidadesEmCliente;
      h += '<div class="s">Em cliente: ' + u.slice(0, 6).map(esc).join('; ') + (u.length > 6 ? '; e mais ' + (u.length - 6) : '') + '</div>';
    }
    return h;
  }
  function fmtDoc(d) {
    d = dig(d);
    if (d.length === 14) return d.replace(/^(\d{2})(\d{3})(\d{3})(\d{4})(\d{2})$/, '$1.$2.$3/$4-$5');
    if (d.length === 11) return d.replace(/^(\d{3})(\d{3})(\d{3})(\d{2})$/, '$1.$2.$3-$4');
    return d;
  }
  function toast(m) { var t = $('toast'); t.textContent = m; t.style.display = 'block'; clearTimeout(toast._t);
    toast._t = setTimeout(function () { t.style.display = 'none'; }, 3500); }
  function carregando(on, txt) { $('carregando').style.display = on ? 'flex' : 'none'; $('carregandoTxt').textContent = txt || 'Aguarde...'; }
  function titulo(t) { $('titulo').textContent = t; }

  function api(metodo, caminho, corpo) {
    var op = { method: metodo, headers: { 'Content-Type': 'application/json' } };
    if (S.token) op.headers['Authorization'] = 'Bearer ' + S.token;
    if (corpo !== undefined) op.body = JSON.stringify(corpo);
    // 1.11.0: endereco relativo (funciona no Wi-Fi, em /, e na nuvem, em /celular/CODIGO/)
    return fetch(caminho.charAt(0) === '/' ? caminho.substring(1) : caminho, op).then(function (r) {
      return r.json().catch(function () { return { ok: false, mensagem: 'Resposta invalida do agente (HTTP ' + r.status + ')' }; })
        .then(function (j) {
          if (r.status === 401 && caminho !== '/api/login') { sair(true); throw new Error(j.mensagem || 'Entre de novo.'); }
          if (!r.ok) throw new Error(j.mensagem || ('Erro HTTP ' + r.status));
          return j;
        });
    }, function () { throw new Error('Sem conexao com a loja. Confira a internet / Wi-Fi do celular.'); });
  }

  function falhou(e) { carregando(false); toast(e.message || String(e)); }

  // 1.25.1: confirmacao desenhada na propria tela (o confirm() do navegador nao aparece em alguns navegadores embutidos)
  function confirmar(texto, sim, nao, perigo) {
    var fundo = document.createElement('div');
    fundo.className = 'confirma';
    fundo.innerHTML = '<div class="caixa"><div class="txt">' + esc(texto) + '</div>' +
      '<button class="btn ' + (perigo ? 'vermelho' : 'verde') + '" data-r="1">' + esc(sim || 'Confirmar') + '</button>' +
      '<button class="btn claro" data-r="0">' + esc(nao || 'Voltar') + '</button></div>';
    document.body.appendChild(fundo);
    return new Promise(function (ok) {
      function fim(r) { if (fundo.parentNode) fundo.parentNode.removeChild(fundo); document.removeEventListener('keydown', tecla); ok(r); }
      function tecla(ev) { if (ev.key === 'Escape') fim(false); }
      document.addEventListener('keydown', tecla);
      fundo.addEventListener('click', function (ev) {
        var b = ev.target.closest ? ev.target.closest('[data-r]') : null;
        if (b) fim(b.getAttribute('data-r') === '1'); else if (ev.target === fundo) fim(false);
      });
      fundo.querySelector('[data-r="1"]').focus();
    });
  }

  // ------------------------------------------------------------------ navegacao
  function ir(rota) { if (location.hash !== '#' + rota) location.hash = rota; else render(); }
  window.addEventListener('hashchange', render);
  document.querySelectorAll('nav button').forEach(function (b) { b.addEventListener('click', function () { ir(b.getAttribute('data-ir')); }); });
  if (PAINEL) $('btnSair').textContent = '← Painel';
  $('btnSair').addEventListener('click', function () {
    if (PAINEL) { location.href = '/app/pedido'; return; }
    confirmar('Sair do app?', 'Sair', 'Ficar').then(function (r) { if (r) sair(false); });
  });

  function render() {
    if (poll) { clearTimeout(poll); poll = null; }
    var logado = !!S.token;
    $('nav').style.display = logado ? 'flex' : 'none';
    $('btnSair').style.display = logado ? 'block' : 'none';
    if (!logado) return telaLogin();
    $('navFiscal').style.display = S.admin ? 'block' : 'none';   // 1.24.0: aba Fiscal so do administrador
    $('navEstoque').style.display = S.admin ? 'block' : 'none';  // 1.25.0: aba Estoque so do administrador
    var h = (location.hash || '#vendas').substring(1), p = h.split('/');
    document.querySelectorAll('nav button').forEach(function (b) {
      b.classList.toggle('ativo', b.getAttribute('data-ir') === p[0] || (p[0] === 'venda' && b.getAttribute('data-ir') === 'vendas'));
    });
    window.scrollTo(0, 0);
    $('tela').removeAttribute('data-venda');
    $('tela').classList.toggle('largo', p[0] === 'nova');   // 1.24.1: nova venda usa a tela toda (produtos | itens)
    if (p[0] === 'nova') return telaNovaVenda();
    if (p[0] === 'clientes') return telaClientes();
    if (p[0] === 'cliente' && p[1]) return telaFicha(parseInt(p[1], 10));
    if (p[0] === 'venda' && p[1]) return telaVenda(parseInt(p[1], 10));
    if (p[0] === 'fiscal' && S.admin) return telaFiscal();
    if (p[0] === 'estoque' && S.admin) return telaEstoque();
    if (p[0] === 'agenda') return telaAgenda();
    return telaVendas();
  }

  // ------------------------------------------------------------------ AGENDA DE ENTREGAS (1.31.3)
  // Calendario do mes com as entregas (azul) e retiradas (laranja) marcadas no "Entregar" do sistema e no app.
  var AG = { mes: '', dia: '', marcas: [] };
  function telaAgenda() {
    titulo('Agenda de entregas');
    var hoje = isoData(new Date());
    if (!AG.mes) { AG.mes = hoje.substring(0, 7); AG.dia = hoje; }
    $('tela').innerHTML = '<div class="card"><div style="display:flex;gap:8px;align-items:center">' +
      '<button class="btn claro" id="agAnt" style="flex:none;width:auto;margin:0">&#9664;</button>' +
      '<div id="agMes" style="flex:1;text-align:center;font-weight:700;font-size:17px"></div>' +
      '<button class="btn claro" id="agProx" style="flex:none;width:auto;margin:0">&#9654;</button></div>' +
      '<div class="mini" style="text-align:center;margin:6px 0"><span style="color:#1565c0">&#9632; Entrega</span> &nbsp; ' +
      '<span style="color:#e65100">&#9632; Retirada</span> &nbsp; <a href="#" id="agHoje">Hoje</a></div>' +
      '<div id="agGrade"></div></div><div class="card" id="agLista"></div>';
    var mudar = function (d) {
      var p = AG.mes.split('-'), dt = new Date(parseInt(p[0], 10), parseInt(p[1], 10) - 1 + d, 1);
      AG.mes = isoData(dt).substring(0, 7); AG.dia = isoData(dt); carregarAgenda();
    };
    $('agAnt').addEventListener('click', function () { mudar(-1); });
    $('agProx').addEventListener('click', function () { mudar(1); });
    $('agHoje').addEventListener('click', function (e) { e.preventDefault(); AG.mes = hoje.substring(0, 7); AG.dia = hoje; carregarAgenda(); });
    carregarAgenda();
  }
  function carregarAgenda() {
    var nomes = ['Janeiro', 'Fevereiro', 'Mar&ccedil;o', 'Abril', 'Maio', 'Junho', 'Julho', 'Agosto', 'Setembro', 'Outubro', 'Novembro', 'Dezembro'];
    var p = AG.mes.split('-');
    $('agMes').innerHTML = nomes[parseInt(p[1], 10) - 1] + ' de ' + p[0];
    $('agGrade').innerHTML = '<div class="mini" style="text-align:center"><span class="spin"></span> Carregando...</div>';
    api('GET', '/api/agenda?mes=' + AG.mes).then(function (j) {
      AG.marcas = j.marcas || []; desenharAgenda();
    }).catch(function (e) { $('agGrade').innerHTML = '<div class="aviso erro">' + esc(e.message) + '</div>'; });
  }
  function desenharAgenda() {
    var p = AG.mes.split('-'), ano = parseInt(p[0], 10), mes = parseInt(p[1], 10) - 1;
    var primeiro = new Date(ano, mes, 1).getDay(), dias = new Date(ano, mes + 1, 0).getDate(), hoje = isoData(new Date());
    var h = '<div style="display:grid;grid-template-columns:repeat(7,1fr);gap:3px;text-align:center">';
    ['D', 'S', 'T', 'Q', 'Q', 'S', 'S'].forEach(function (s, i) {
      h += '<div class="mini" style="font-weight:700;color:' + (i === 0 || i === 6 ? '#c62828' : 'inherit') + '">' + s + '</div>';
    });
    for (var i = 0; i < primeiro; i++) h += '<div></div>';
    for (var d = 1; d <= dias; d++) {
      var iso = AG.mes + '-' + ('0' + d).slice(-2), ent = 0, ret = 0;
      AG.marcas.forEach(function (m) { if (m.dia === iso) { if (m.tipo === 'RETIRADA') ret++; else ent++; } });
      var sel = iso === AG.dia;
      h += '<div data-dia="' + iso + '" style="cursor:pointer;border-radius:8px;padding:4px 0;min-height:44px;border:' +
        (sel ? '2px solid #1565c0' : '1px solid var(--borda)') + ';background:' + (sel ? '#e3eefa' : iso === hoje ? '#fff8e1' : 'var(--cartao)') + '">' +
        '<div style="font-weight:700">' + d + '</div>' +
        (ent ? '<div style="font-size:11px;color:#1565c0;font-weight:700">' + ent + ' E</div>' : '') +
        (ret ? '<div style="font-size:11px;color:#e65100;font-weight:700">' + ret + ' R</div>' : '') + '</div>';
    }
    $('agGrade').innerHTML = h + '</div>';
    $('agGrade').querySelectorAll('[data-dia]').forEach(function (el) {
      el.addEventListener('click', function () { AG.dia = el.getAttribute('data-dia'); desenharAgenda(); });
    });
    var doDia = AG.marcas.filter(function (m) { return m.dia === AG.dia; });
    var l = '<h2>' + esc(AG.dia.split('-').reverse().join('/')) + ' - ' + doDia.length + ' marca&ccedil;&atilde;o(&otilde;es)</h2>';
    if (!doDia.length) l += '<div class="mini">Nenhuma entrega ou retirada neste dia.</div>';
    doDia.forEach(function (m) {
      var cor = m.tipo === 'RETIRADA' ? '#e65100' : '#1565c0';
      l += '<div style="padding:9px 2px;border-bottom:1px solid var(--borda)' + (m.appVenda ? ';cursor:pointer" data-app="' + m.appVenda : '') + '">' +
        '<div style="font-weight:700;color:' + cor + '">' + esc(m.tipo) + ' - pedido ' + esc(m.pedido) + (m.cancelado ? ' (cancelado)' : '') + '</div>' +
        '<div>' + esc(m.cliente) + '</div>' +
        (m.endereco ? '<div class="mini">' + esc(m.endereco) + '</div>' : '') +
        (m.observacoes ? '<div class="mini">Obs.: ' + esc(m.observacoes) + '</div>' : '') +
        '<div class="mini">R$ ' + esc(Number(m.valor || 0).toFixed(2).replace('.', ',')) + (m.appVenda ? ' - toque para abrir o pedido do app' : '') + '</div></div>';
    });
    $('agLista').innerHTML = l;
    $('agLista').querySelectorAll('[data-app]').forEach(function (el) {
      el.addEventListener('click', function () { ir('venda/' + el.getAttribute('data-app')); });
    });
  }

  // ------------------------------------------------------------------ ESTOQUE (1.25.0)
  // Contagem (o estoque passa a ser o numero contado) ou entrada (soma), pelo mesmo caminho da tela EST do desktop.
  var E = { q: '', produtos: [], sel: null, modo: 'contagem', lancados: [], cad: null };
  // 1.27.0: produto inativo (baixado do cadastro): vermelho e riscado, igual aos relatorios do sistema
  function tagInativo(p) { return p && p.ativo === false ? '<div style="margin:2px 0"><span class="tag INATIVO">INATIVO</span></div>' : ''; }
  function numBr(t) {
    t = String(t == null ? '' : t).trim().replace(/\s/g, '');
    if (t.indexOf(',') >= 0) t = t.replace(/\./g, '').replace(',', '.');
    return t === '' ? NaN : Number(t);
  }
  function telaEstoque() {
    titulo('Estoque');
    $('tela').innerHTML =
      '<div class="card"><div class="linha" style="align-items:center"><h2 style="margin:0">Estoque da loja</h2>' +
      '<button class="btn claro" id="eNovo" style="flex:0 0 auto">+ Novo produto</button></div>' +
      '<div class="linha"><div><input id="eBusca" placeholder="Descricao, codigo ou EAN" value="' + esc(E.q) + '"></div>' +
      '<button class="btn" id="eBuscar">Buscar</button></div>' +
      '<div class="lista" id="eLista"></div></div>' +
      '<div class="card" id="eCad" style="display:none"></div>' +
      '<div class="card" id="eLanc" style="display:none"></div>' +
      '<div class="card" id="eFeitos" style="display:none"></div>';
    $('eBuscar').addEventListener('click', buscar);
    $('eBusca').addEventListener('keydown', function (ev) { if (ev.key === 'Enter') buscar(); });
    $('eNovo').addEventListener('click', function () { E.cad = { modo: 'novo', modelo: null, achados: [] }; desenharCad(); });
    desenharLista(); desenharLanc(); desenharFeitos(); desenharCad();
    if (!E.produtos.length && !E.cad) $('eBusca').focus();

    function buscar() {
      E.q = $('eBusca').value.trim();
      if (!E.q) { toast('Digite o produto.'); return; }
      $('eLista').innerHTML = '<div class="vazio"><span class="spin"></span></div>';
      api('GET', '/api/estoque/produtos?q=' + encodeURIComponent(E.q)).then(function (j) {
        E.produtos = j.produtos || [];
        if (E.produtos.length === 1) E.sel = E.produtos[0];
        desenharLista(); desenharLanc();
      }).catch(function (e) { $('eLista').innerHTML = '<div class="aviso erro">' + esc(e.message) + '</div>'; });
    }
    function desenharLista() {
      if (!E.q) { $('eLista').innerHTML = '<div class="vazio">Busque o produto e toque nele para lancar a quantidade.</div>'; return; }
      if (!E.produtos.length) { $('eLista').innerHTML = '<div class="vazio">Nenhum produto encontrado.</div>'; return; }
      $('eLista').innerHTML = E.produtos.map(function (p, i) {
        var ativo = E.sel && E.sel.controle === p.controle;
        return '<div class="item' + (ativo ? ' naVenda' : '') + (p.ativo === false ? ' inativo' : '') + '" data-i="' + i + '"><div><div class="t">' + esc(p.descricao) + '</div>' + tagInativo(p) +
          '<div class="s">Cod ' + esc(p.codigo || p.controle) + (p.ean ? ' - EAN ' + esc(p.ean) : '') + ' - ' + esc(p.unidade) + '</div>' +
          (p.controlaUnidades ? '<div class="s" style="color:var(--laranja)">Controlado por unidade (chopeira): ajuste no sistema</div>' : '') +
          '</div><div class="dir"><div class="t">' + qtdTxt(p.saldo) + '</div><div class="s">em estoque</div></div></div>';
      }).join('');
      $('eLista').querySelectorAll('.item').forEach(function (el) {
        el.addEventListener('click', function () {
          E.sel = E.produtos[+el.getAttribute('data-i')];
          desenharLista(); desenharLanc();
          $('eLanc').scrollIntoView({ behavior: 'smooth', block: 'start' });
        });
      });
    }
    function desenharLanc(segundo) {
      var p = E.sel, box = $('eLanc');
      if (!p) { box.style.display = 'none'; return; }
      box.style.display = 'block';
      if (p.controlaUnidades) {
        box.innerHTML = '<h2>' + esc(p.descricao) + '</h2><div class="aviso atencao">Este produto e controlado por unidade (chopeira / equipamento). ' +
          'O estoque dele vem das unidades cadastradas: ajuste no sistema, em Estoque &gt; Produtos Controlados.</div>' +
          '<button class="btn claro" id="eEditar">Alterar cadastro / inativar</button>';
        $('eEditar').addEventListener('click', abrirCadastro);
        return;
      }
      box.innerHTML = '<h2' + (p.ativo === false ? ' class="riscado"' : '') + '>' + esc(p.descricao) + '</h2>' + tagInativo(p) +
        '<div class="mini">Cod ' + esc(p.codigo || p.controle) + ' - ' + esc(p.unidade) + '</div>' +
        '<div class="total" style="text-align:left;font-size:18px;margin:8px 0">Estoque atual: ' + qtdTxt(p.saldo) + ' ' + esc(p.unidade) + '</div>' +
        '<label class="check"><input type="radio" name="eModo" value="contagem"' + (E.modo === 'contagem' ? ' checked' : '') + '> ' +
        '<span><b>Contagem</b> - o estoque passa a ser o numero digitado (estoque inicial / inventario)</span></label>' +
        '<label class="check"><input type="radio" name="eModo" value="entrada"' + (E.modo === 'entrada' ? ' checked' : '') + '> ' +
        '<span><b>Entrada</b> - soma ao estoque atual (chegou mercadoria)</span></label>' +
        '<label id="eQtdRot">' + (E.modo === 'entrada' ? 'Quantidade que entrou' : 'Quantidade contada') + '</label>' +
        '<input id="eQtd" inputmode="decimal" placeholder="0" autocomplete="off">' +
        '<div id="ePrevia" class="mini" style="margin-top:6px"></div>' +
        '<label>Motivo (opcional)</label><input id="eMotivo" maxlength="150" placeholder="' + (E.modo === 'entrada' ? 'Entrada lancada pelo App de Vendas' : 'Contagem pelo App de Vendas') + '">' +
        (segundo ? '<div class="aviso atencao" style="margin-top:10px">' + esc(segundo) + '</div>' +
          '<label>Segundo administrador</label><input id="eU2" autocomplete="off" autocapitalize="off">' +
          '<label>Senha dele</label><input id="eS2" type="password" autocomplete="off">' : '') +
        '<label class="check"><input type="checkbox" id="eImpCada"' + (lerGuardado('appvendas.impEstoque') === '1' ? ' checked' : '') +
        '> Imprimir cada ajuste na termica da loja ao gravar</label>' +
        '<button class="btn verde" id="eGravar">' + (segundo ? 'Confirmar com o 2o administrador' : 'Gravar') + '</button>' +
        '<button class="btn claro" id="eEditar">Alterar cadastro / inativar</button>' +
        '<button class="btn claro" id="eDerivados">Produtos que baixam deste estoque (barril, growler...)</button>' +
        '<button class="btn claro" id="eFechar">Fechar</button>';
      $('eEditar').addEventListener('click', abrirCadastro);
      $('eDerivados').addEventListener('click', function () { abrirDerivados(E.sel, ''); });
      box.querySelectorAll('input[name="eModo"]').forEach(function (r) {
        r.addEventListener('change', function () { E.modo = r.value; desenharLanc(); });
      });
      if (segundo && E.qtdPendente != null) $('eQtd').value = E.qtdPendente;
      $('eQtd').addEventListener('input', previa);
      $('eQtd').addEventListener('keydown', function (ev) { if (ev.key === 'Enter') gravar(); });
      $('eGravar').addEventListener('click', gravar);
      $('eImpCada').addEventListener('change', function () { guardar('appvendas.impEstoque', this.checked ? '1' : '0'); });
      $('eFechar').addEventListener('click', function () { E.sel = null; desenharLista(); desenharLanc(); });
      previa();
      if (segundo) $('eU2').focus(); else $('eQtd').focus();
    }
    function previa() {
      var p = E.sel, v = numBr($('eQtd').value), saldo = Number(p.saldo);
      if (isNaN(v) || v < 0) { $('ePrevia').textContent = ''; return; }
      var novo = E.modo === 'entrada' ? saldo + v : v, dif = Math.round((novo - saldo) * 1000) / 1000;
      $('ePrevia').innerHTML = 'Estoque: <b>' + qtdTxt(saldo) + '</b> &rarr; <b>' + qtdTxt(novo) + '</b> ' + esc(p.unidade) +
        ' (<span style="color:' + (dif < 0 ? 'var(--vermelho)' : 'var(--verde)') + '">' + (dif > 0 ? '+' : '') + qtdTxt(dif) + '</span>)' +
        (dif < 0 ? '<br>Baixa estoque: o sistema pede a senha de outro administrador.' : '');
    }
    function gravar() {
      var p = E.sel, v = numBr($('eQtd').value), saldo = Number(p.saldo);
      if (isNaN(v) || v < 0 || (E.modo === 'entrada' && v <= 0)) { toast('Digite a quantidade.'); return; }
      var novo = E.modo === 'entrada' ? saldo + v : v;
      var corpo = { controle: p.controle, quantidade: String(v), modo: E.modo, saldoEsperado: String(p.saldo), motivo: $('eMotivo').value.trim(),
        imprimir: lerGuardado('appvendas.impEstoque') === '1' };
      if ($('eU2')) { corpo.segundoUsuario = $('eU2').value.trim(); corpo.segundaSenha = $('eS2').value; }
      var qtdDigitada = $('eQtd').value;
      // diferenca grande: confirma (erro de digitacao, ex.: 12 virou 1200)
      if (Math.abs(novo - saldo) >= Math.max(50, Math.abs(saldo) * 2)) {
        confirmar(p.descricao + '\n\nEstoque ' + qtdTxt(saldo) + ' -> ' + qtdTxt(novo) + ' ' + p.unidade + '.\nA diferenca e grande. Confere?',
          'Sim, gravar', 'Corrigir').then(function (r) { if (r) enviar(corpo, qtdDigitada); else $('eQtd').focus(); });
      } else enviar(corpo, qtdDigitada);
    }
    function enviar(corpo, qtdDigitada) {
      var p = E.sel;
      carregando(true, 'Gravando...');
      api('POST', '/api/estoque/lancar', corpo).then(function (j) {
        carregando(false);
        if (j.precisaSegundoAdmin) { E.qtdPendente = qtdDigitada; desenharLanc(j.mensagem); return; }
        E.qtdPendente = null;
        toast(j.mensagem + (j.impressao ? '\n' + j.impressao : ''));
        var np = j.produto || p;
        E.lancados.unshift({ descricao: np.descricao, unidade: np.unidade, antes: j.antes, depois: np.saldo, dif: j.diferenca,
          tipo: j.tipo || '', movimento: j.movimento || 0, hora: new Date().toTimeString().substring(0, 5) });
        E.produtos = E.produtos.map(function (x) { return x.controle === np.controle ? np : x; });
        E.sel = null;
        desenharLista(); desenharLanc(); desenharFeitos();
        $('eBusca').value = ''; $('eBusca').focus();
      }).catch(function (e) {
        falhou(e);
        if (/mudou/.test(e.message)) { E.sel = null; buscar(); }   // saldo mudou (venda no caixa): recarrega
      });
    }
    // ---- 1.26.0: cadastro de produto (alterar descricao / preco / EAN, inativar / reativar, incluir copiando a tributacao de um modelo)
    function abrirCadastro() {
      var p = E.sel;
      carregando(true, 'Abrindo cadastro...');
      api('GET', '/api/produto/detalhe?controle=' + p.controle).then(function (j) {
        carregando(false);
        E.unidades = j.unidades || E.unidades;
        E.cad = { modo: 'editar', p: j.produto };
        desenharCad();
      }).catch(falhou);
    }
    function desenharCad() {
      var box = $('eCad'), c = E.cad;
      if (!c) { box.style.display = 'none'; box.innerHTML = ''; return; }
      box.style.display = 'block';
      if (c.modo === 'derivados') return desenharDerivados(c);
      if (c.modo === 'editar') {
        var p = c.p;
        box.innerHTML = '<h2>Cadastro do produto</h2>' +
          '<div class="mini">Cod ' + esc(p.codigo || p.controle) + ' - ' + esc(p.unidade) + (p.ncm ? ' - NCM ' + esc(p.ncm) : '') + '</div>' +
          (p.ativo ? '' : '<div class="aviso erro">Produto INATIVO: nao aparece no PDV, no orcamento nem no celular.</div>') +
          '<label>Descricao</label><input id="cDesc" maxlength="120" value="' + esc(p.descricao) + '" autocapitalize="characters">' +
          '<div class="linha"><div><label>Preco de venda (R$)</label><input id="cPreco" inputmode="decimal" value="' + esc(Number(p.preco).toFixed(2).replace('.', ',')) + '"></div>' +
          '<div><label>EAN (codigo de barras)</label><input id="cEan" inputmode="numeric" maxlength="14" value="' + esc(p.ean) + '"></div></div>' +
          '<button class="btn verde" id="cSalvar">Salvar alteracoes</button>' +
          '<button class="btn ' + (p.ativo ? 'vermelho' : '') + '" id="cAtivo">' + (p.ativo ? 'Inativar produto' : 'Reativar produto') + '</button>' +
          '<div id="cOrigem" style="margin-top:14px;padding-top:10px;border-top:1px solid var(--borda)"></div>' +
          '<button class="btn claro" id="cFechar">Fechar</button>';
        desenharOrigem(p, c);
        $('cSalvar').addEventListener('click', function () {
          var preco = numBr($('cPreco').value);
          if (isNaN(preco) || preco < 0) { toast('Preco invalido.'); return; }
          alterar({ controle: p.controle, descricao: $('cDesc').value.trim(), preco: preco.toFixed(2), ean: dig($('cEan').value) });
        });
        $('cAtivo').addEventListener('click', function () {
          var txt = p.ativo
            ? 'Inativar ' + p.descricao + '?\n\nEle some do PDV, do orcamento e do celular. O estoque e o historico continuam. Da para reativar depois.'
            : 'Reativar ' + p.descricao + '?\n\nEle volta a aparecer no PDV, no orcamento e no celular.';
          confirmar(txt, p.ativo ? 'Inativar' : 'Reativar', 'Voltar', p.ativo).then(function (r) {
            if (r) alterar({ controle: p.controle, ativo: !p.ativo });
          });
        });
        $('cFechar').addEventListener('click', function () { E.cad = null; desenharCad(); });
        box.scrollIntoView({ behavior: 'smooth', block: 'start' });
        return;
      }
      // novo produto
      var un = E.unidades || ['UN', 'L', 'KG', 'CX', 'PCT', 'SC', 'FD', 'M', 'PC', 'G', 'ML', 'DZ', 'LT'];
      var m = c.modelo, v = c.valores || {};
      box.innerHTML = '<h2>Novo produto</h2>' +
        '<label>Descricao</label><input id="nDesc" maxlength="120" autocapitalize="characters" value="' + esc(v.descricao || '') + '">' +
        '<div class="linha"><div><label>Unidade</label><select id="nUn">' + un.map(function (u) {
          return '<option' + (u === (v.unidade || (m && m.unidade) || 'UN') ? ' selected' : '') + '>' + esc(u) + '</option>'; }).join('') + '</select></div>' +
        '<div><label>Preco de venda (R$)</label><input id="nPreco" inputmode="decimal" value="' + esc(v.preco || '') + '"></div></div>' +
        '<div class="linha"><div><label>EAN (opcional)</label><input id="nEan" inputmode="numeric" maxlength="14" value="' + esc(v.ean || '') + '"></div>' +
        '<div><label>NCM (opcional)</label><input id="nNcm" inputmode="numeric" maxlength="8" placeholder="' + esc(m && m.ncm ? m.ncm : 'do modelo') + '" value="' + esc(v.ncm || '') + '"></div></div>' +
        '<label>Produto modelo (a nota fiscal usa a tributacao dele: NCM, CFOP, CST, aliquotas)</label>' +
        (m ? '<div class="aviso bom">' + esc(m.descricao) + '<br><span class="mini">Cod ' + esc(m.codigo || m.controle) + ' - NCM ' + esc(m.ncm || '?') +
              ' - CFOP ' + esc(m.cfop || '?') + '</span></div><button class="btn claro" id="nTrocar">Trocar o modelo</button>'
           : '<div class="linha"><div><input id="nModBusca" placeholder="Um produto parecido (ex.: outra cerveja)"></div><button class="btn" id="nModBuscar">Buscar</button></div>' +
             '<div class="lista" id="nModLista">' + (c.achados || []).map(function (x, i) {
               return '<div class="item' + (x.ativo === false ? ' inativo' : '') + '" data-m="' + i + '"><div><div class="t">' + esc(x.descricao) + '</div>' + tagInativo(x) + '<div class="s">Cod ' + esc(x.codigo || x.controle) +
                 ' - ' + esc(x.unidade) + '</div></div></div>'; }).join('') + '</div>') +
        '<p class="mini">O produto entra com estoque 0: depois de incluir, lance a quantidade em Contagem.</p>' +
        '<button class="btn verde" id="nIncluir">Incluir produto</button><button class="btn claro" id="nFechar">Cancelar</button>';
      function lerValores() {
        c.valores = { descricao: $('nDesc').value, unidade: $('nUn').value, preco: $('nPreco').value, ean: $('nEan').value, ncm: $('nNcm').value };
      }
      if (m) $('nTrocar').addEventListener('click', function () { lerValores(); c.modelo = null; desenharCad(); });
      else {
        var buscarModelo = function () {
          var t = $('nModBusca').value.trim();
          if (!t) { toast('Digite um produto parecido.'); return; }
          lerValores();
          api('GET', '/api/estoque/produtos?q=' + encodeURIComponent(t)).then(function (j) {
            c.achados = j.produtos || [];
            if (!c.achados.length) toast('Nenhum produto encontrado.');
            desenharCad();
          }).catch(falhou);
        };
        $('nModBuscar').addEventListener('click', buscarModelo);
        $('nModBusca').addEventListener('keydown', function (ev) { if (ev.key === 'Enter') buscarModelo(); });
        box.querySelectorAll('[data-m]').forEach(function (el) {
          el.addEventListener('click', function () {
            lerValores();
            var x = c.achados[+el.getAttribute('data-m')];
            carregando(true, 'Lendo o modelo...');
            api('GET', '/api/produto/detalhe?controle=' + x.controle).then(function (j) {
              carregando(false); E.unidades = j.unidades || E.unidades; c.modelo = j.produto; c.achados = []; desenharCad();
            }).catch(falhou);
          });
        });
      }
      $('nFechar').addEventListener('click', function () { E.cad = null; desenharCad(); });
      $('nIncluir').addEventListener('click', function () {
        lerValores();
        var preco = numBr(c.valores.preco);
        if (c.valores.descricao.trim().length < 3) { toast('Digite a descricao.'); $('nDesc').focus(); return; }
        if (isNaN(preco) || preco <= 0) { toast('Digite o preco de venda.'); $('nPreco').focus(); return; }
        if (!c.modelo) { toast('Escolha o produto modelo.'); $('nModBusca').focus(); return; }
        var corpo = { modelo: c.modelo.controle, descricao: c.valores.descricao.trim(), unidade: c.valores.unidade, preco: preco.toFixed(2),
          ean: dig(c.valores.ean), ncm: dig(c.valores.ncm) };
        confirmar('Incluir ' + corpo.descricao.toUpperCase() + '\n' + corpo.unidade + ' - ' + moeda(preco) + '\nTributacao de: ' + c.modelo.descricao + '?',
          'Incluir', 'Voltar').then(function (r) {
          if (!r) return;
          carregando(true, 'Incluindo...');
          api('POST', '/api/produto/incluir', corpo).then(function (j) {
            carregando(false); toast(j.mensagem);
            var np = j.produto;
            E.cad = null; E.q = np.descricao;
            E.sel = { controle: np.controle, codigo: np.codigo, ean: np.ean, descricao: np.descricao, unidade: np.unidade, saldo: '0', controlaUnidades: false };
            E.produtos = [E.sel]; E.modo = 'contagem';
            $('eBusca').value = E.q;
            desenharCad(); desenharLista(); desenharLanc();
          }).catch(falhou);
        });
      });
      if (!m && !(c.achados || []).length && !(c.valores && c.valores.descricao)) $('nDesc').focus();
      box.scrollIntoView({ behavior: 'smooth', block: 'start' });
    }
    // ---- 1.27.1: pela ORIGEM (ex.: 100294 CHOPP KREMER PILSEN): lista dos produtos (barril 10, barril 20, growler 1 L)
    // com a capacidade de cada um; toda venda deles baixa da origem
    function capacidadeSugerida(desc) {
      var m = String(desc || '').toUpperCase().match(/(\d+(?:[.,]\d+)?)\s*(ML|LITROS?|LTS?|L)\b/);
      if (!m) return '';
      var v = Number(m[1].replace(',', '.'));
      if (m[2] === 'ML') v = v / 1000;
      return v > 0 ? String(Math.round(v * 1000) / 1000).replace('.', ',') : '';
    }
    function abrirDerivados(origem, q) {
      carregando(true, 'Carregando...');
      api('GET', '/api/produto/derivados?controle=' + origem.controle + '&q=' + encodeURIComponent(q || '')).then(function (j) {
        carregando(false);
        var ant = E.cad && E.cad.modo === 'derivados' ? E.cad : null;
        var valores = ant ? ant.valores : {};
        E.cad = { modo: 'derivados', origem: origem, q: q || '', dados: j, valores: valores || {} };
        desenharCad();
      }).catch(falhou);
    }
    function desenharDerivados(c) {
      var box = $('eCad'), o = c.origem, j = c.dados, lista = j.produtos || [];
      function valor(x) { return c.valores[x.controle] != null ? c.valores[x.controle] : (x.fator || ''); }
      var h = '<h2>Produtos que baixam de:<br>' + esc(o.codigo || o.controle) + ' - ' + esc(o.descricao) + '</h2>' +
        '<div class="mini">Estoque ' + qtdTxt(o.saldo) + ' ' + esc(o.unidade) + '. Informe quanto de ' + esc(o.unidade) +
        ' vai em 1 unidade de cada produto (barril de 10 litros = 10, growler de 1 litro = 1). Vazio = nao baixa daqui.</div>' +
        (j.avisoOrigem ? '<div class="aviso erro">' + esc(j.avisoOrigem) + '</div>' : '') +
        '<div class="linha" style="margin-top:8px"><div><input id="dBusca" placeholder="Buscar produtos (ex.: PILSEN)" value="' + esc(c.q) + '"></div>' +
        '<button class="btn" id="dBuscar">Buscar</button></div>';
      if (!lista.length) h += '<div class="vazio">' + (c.q ? 'Nenhum produto encontrado.' : 'Nenhum produto baixa deste estoque ainda. Busque (ex.: PILSEN) e informe a capacidade.') + '</div>';
      else h += '<div class="lista">' + lista.map(function (x, i) {
        var sug = capacidadeSugerida(x.descricao);
        return '<div class="item' + (x.ativo === false ? ' inativo' : '') + (x.ligado ? ' naVenda' : '') + '" style="cursor:default;align-items:center"><div>' +
          '<div class="t">' + esc(x.descricao) + '</div>' + tagInativo(x) +
          '<div class="s">Cod ' + esc(x.codigo || x.controle) + ' - ' + esc(x.unidade) + ' - estoque ' + esc(x.saldo) + (x.ligado ? ' - <b style="color:var(--verde)">baixa daqui</b>' : '') + '</div>' +
          (x.aviso ? '<div class="s" style="color:var(--laranja)">' + esc(x.aviso) + '</div>' : '') + '</div>' +
          '<div class="dir" style="display:flex;align-items:center;gap:4px">' +
          (x.bloqueado ? '' : '<input data-cap="' + i + '" inputmode="decimal" style="width:76px;text-align:right;padding:8px" placeholder="' + esc(sug) +
            '" value="' + esc(valor(x)) + '"><span class="mini">' + esc(o.unidade) + '</span>') + '</div></div>';
      }).join('') + '</div>';
      h += (lista.some(function (x) { return !x.bloqueado && !valor(x) && capacidadeSugerida(x.descricao); })
            ? '<button class="btn claro" id="dSugestao">Preencher as vazias com a capacidade do nome</button>' : '') +
        '<button class="btn verde" id="dSalvar">Salvar capacidades</button><button class="btn claro" id="dFechar">Fechar</button>';
      box.innerHTML = h;
      function lerCampos() {
        box.querySelectorAll('[data-cap]').forEach(function (el) { c.valores[lista[+el.getAttribute('data-cap')].controle] = el.value.trim(); });
      }
      var buscar = function () { lerCampos(); abrirDerivados(o, $('dBusca').value.trim()); };
      $('dBuscar').addEventListener('click', buscar);
      $('dBusca').addEventListener('keydown', function (ev) { if (ev.key === 'Enter') buscar(); });
      if ($('dSugestao')) $('dSugestao').addEventListener('click', function () {
        lerCampos();
        lista.forEach(function (x) { if (!x.bloqueado && !valor(x)) { var s = capacidadeSugerida(x.descricao); if (s) c.valores[x.controle] = s; } });
        desenharDerivados(c);
      });
      $('dFechar').addEventListener('click', function () { E.cad = null; desenharCad(); });
      $('dSalvar').addEventListener('click', function () {
        lerCampos();
        var itens = [], linhas = [];
        for (var i = 0; i < lista.length; i++) {
          var x = lista[i];
          if (x.bloqueado) continue;
          var novo = String(c.valores[x.controle] != null ? c.valores[x.controle] : (x.fator || '')).trim(), velho = String(x.fator || '').trim();
          if (numBr(novo) === numBr(velho) || (novo === '' && velho === '')) continue;
          if (novo !== '' && !(numBr(novo) > 0)) { toast('Capacidade invalida em ' + x.descricao + '.'); return; }
          itens.push({ controle: x.controle, fator: novo === '' ? '' : String(numBr(novo)) });
          linhas.push((novo === '' ? 'NAO baixa mais: ' : novo + ' ' + o.unidade + ' - ') + x.descricao);
        }
        if (!itens.length) { toast('Nada mudou.'); return; }
        confirmar('Baixar de ' + o.descricao + ':\n\n' + linhas.join('\n') + '\n\nConfere?', 'Salvar', 'Voltar').then(function (ok) {
          if (!ok) return;
          carregando(true, 'Gravando...');
          api('POST', '/api/produto/derivados', { origem: o.controle, itens: itens }).then(function (r) {
            carregando(false);
            toast(r.mensagem);
            E.cad = { modo: 'derivados', origem: o, q: '', dados: r, valores: {} };
            desenharCad();
          }).catch(falhou);
        });
      });
      box.scrollIntoView({ behavior: 'smooth', block: 'start' });
    }

    // ---- 1.27.1: produto origem (ex.: barril de chopp baixa os litros do chopp a granel)
    function desenharOrigem(p, c) {
      var box = $('cOrigem'), r = p.regraOrigem;
      var h = '<h2 style="margin-bottom:4px">Produto origem (baixa de outro estoque)</h2>';
      if (r && !c.editOrigem) {
        h += '<div class="aviso bom">Cada 1 ' + esc(p.unidade) + ' vendido tira <b>' + esc(r.fator) + ' ' + esc(r.origemUnidade) + '</b> de<br><b>' +
          esc(r.origemCodigo) + ' - ' + esc(r.origemDescricao) + '</b> (saldo ' + esc(r.origemSaldo) + ' ' + esc(r.origemUnidade) + ')</div>' +
          '<div class="linha"><button class="btn claro" id="oTrocar">Trocar</button><button class="btn claro" id="oRemover">Remover regra</button>' +
          '<button class="btn" id="oTransf">Transferir agora</button></div>' +
          '<div id="oTransfBox" style="display:none"><label>Quantas unidades de ' + esc(p.descricao) + ' passar da origem? (saldo atual ' + esc(r.saldo) + ')</label>' +
          '<div class="linha"><div><input id="oTransfQtd" inputmode="decimal" placeholder="0"></div><button class="btn verde" id="oTransfOk">Transferir</button></div></div>';
        box.innerHTML = h;
        $('oTrocar').addEventListener('click', function () { c.editOrigem = true; c.origemEsc = null; c.origemAchados = []; desenharOrigem(p, c); });
        $('oRemover').addEventListener('click', function () {
          confirmar('Remover a regra de ' + p.descricao + '?\nAs vendas passam a baixar so o proprio produto.', 'Remover', 'Voltar', true)
            .then(function (ok) { if (ok) enviarOrigem({ controle: p.controle, remover: true }); });
        });
        $('oTransf').addEventListener('click', function () {
          var neg = numBr(r.saldo) < 0;
          $('oTransfBox').style.display = 'block';
          if (neg) $('oTransfQtd').value = String(r.saldo).replace('-', '');   // sugere zerar o negativo
          $('oTransfQtd').focus();
        });
        $('oTransfOk').addEventListener('click', function () {
          var q = numBr($('oTransfQtd').value);
          if (isNaN(q) || q <= 0) { toast('Quantidade invalida.'); return; }
          confirmar('Transferir ' + qtdTxt(q) + ' ' + p.unidade + ' para ' + p.descricao + '?\nBaixa ' + qtdTxt(q * numBr(r.fator)) + ' ' +
            r.origemUnidade + ' de ' + r.origemDescricao + '.', 'Transferir', 'Voltar').then(function (ok) {
            if (ok) enviarOrigem({ controle: p.controle, transferir: String(q) });
          });
        });
        return;
      }
      if (!r && !c.editOrigem) {
        box.innerHTML = h + '<div class="mini">Ex.: CHOPP BARRIL 50L tira 50 L do CHOPP PILSEN a granel a cada unidade vendida.</div>' +
          '<button class="btn claro" id="oDefinir">Definir produto origem</button>';
        $('oDefinir').addEventListener('click', function () { c.editOrigem = true; c.origemEsc = null; c.origemAchados = []; desenharOrigem(p, c); });
        return;
      }
      var o = c.origemEsc;
      h += o ? '<div class="aviso bom">' + esc(o.codigo || o.controle) + ' - ' + esc(o.descricao) + ' (saldo ' + qtdTxt(o.saldo) + ' ' + esc(o.unidade) + ')</div>'
        : '<label>Tira o estoque de (produto que tem o estoque)</label><div class="linha"><div><input id="oBusca" placeholder="Ex.: 100294 ou CHOPP PILSEN"></div>' +
          '<button class="btn" id="oBuscar">Buscar</button></div><div class="lista" id="oLista">' + (c.origemAchados || []).map(function (x, i) {
            return '<div class="item' + (x.ativo === false ? ' inativo' : '') + '" data-o="' + i + '"><div><div class="t">' + esc(x.descricao) + '</div><div class="s">Cod ' +
              esc(x.codigo || x.controle) + ' - ' + esc(x.unidade) + '</div></div><div class="dir"><div class="t">' + qtdTxt(x.saldo) + '</div></div></div>';
          }).join('') + '</div>';
      h += '<label>Quanto da origem em 1 ' + esc(p.unidade) + ' vendido' + (o ? ' (' + esc(o.unidade) + ')' : '') + '</label>' +
        '<input id="oFator" inputmode="decimal" placeholder="Ex.: 50" value="' + esc(c.origemFator || '') + '">' +
        '<div id="oEx" class="mini" style="margin-top:4px"></div>' +
        '<div class="linha" style="margin-top:8px">' + (o ? '<button class="btn claro" id="oOutra">Outra origem</button>' : '') +
        '<button class="btn verde" id="oSalvar">Salvar regra</button><button class="btn claro" id="oCancelar">Cancelar</button></div>';
      box.innerHTML = h;
      function exemplo() {
        c.origemFator = $('oFator').value;
        var f = numBr(c.origemFator);
        $('oEx').textContent = o && f > 0 ? 'Ex.: vendeu 2 ' + p.unidade + ' -> baixa ' + qtdTxt(2 * f) + ' ' + o.unidade + ' de ' + o.descricao +
          ' (saldo ' + qtdTxt(o.saldo) + ' -> ' + qtdTxt(Number(o.saldo) - 2 * f) + ')' : '';
      }
      $('oFator').addEventListener('input', exemplo); exemplo();
      if (!o) {
        var buscar = function () {
          var t = $('oBusca').value.trim();
          if (!t) { toast('Digite o produto origem.'); return; }
          c.origemFator = $('oFator').value;
          api('GET', '/api/estoque/produtos?q=' + encodeURIComponent(t)).then(function (j) {
            c.origemAchados = (j.produtos || []).filter(function (x) { return x.controle !== p.controle; });
            if (!c.origemAchados.length) toast('Nenhum produto encontrado.');
            desenharOrigem(p, c);
          }).catch(falhou);
        };
        $('oBuscar').addEventListener('click', buscar);
        $('oBusca').addEventListener('keydown', function (ev) { if (ev.key === 'Enter') buscar(); });
        box.querySelectorAll('[data-o]').forEach(function (el) {
          el.addEventListener('click', function () {
            c.origemFator = $('oFator').value; c.origemEsc = c.origemAchados[+el.getAttribute('data-o')]; desenharOrigem(p, c);
          });
        });
      } else $('oOutra').addEventListener('click', function () { c.origemFator = $('oFator').value; c.origemEsc = null; desenharOrigem(p, c); });
      $('oCancelar').addEventListener('click', function () { c.editOrigem = false; desenharOrigem(p, c); });
      $('oSalvar').addEventListener('click', function () {
        var f = numBr($('oFator').value);
        if (!o) { toast('Escolha o produto origem.'); return; }
        if (isNaN(f) || f <= 0) { toast('Informe quanto da origem vai em 1 unidade (ex.: 50).'); $('oFator').focus(); return; }
        confirmar(p.descricao + '\n\nCada 1 ' + p.unidade + ' vendido tira ' + qtdTxt(f) + ' ' + o.unidade + ' de ' + o.descricao + '. Confere?',
          'Salvar regra', 'Voltar').then(function (ok) { if (ok) enviarOrigem({ controle: p.controle, origem: o.controle, fator: String(f) }); });
      });
    }
    function enviarOrigem(corpo) {
      carregando(true, 'Gravando...');
      api('POST', '/api/produto/origem', corpo).then(function (j) {
        carregando(false); toast(j.mensagem);
        E.cad = { modo: 'editar', p: j.produto };
        desenharCad();
      }).catch(falhou);
    }
    function alterar(corpo) {
      carregando(true, 'Gravando...');
      api('POST', '/api/produto/alterar', corpo).then(function (j) {
        carregando(false); toast(j.mensagem);
        var np = j.produto;
        E.cad = { modo: 'editar', p: np };
        E.produtos = E.produtos.map(function (x) { return x.controle === np.controle ? Object.assign({}, x, { descricao: np.descricao, ean: np.ean, ativo: np.ativo }) : x; });
        if (E.sel && E.sel.controle === np.controle) E.sel = Object.assign({}, E.sel, { descricao: np.descricao, ean: np.ean, ativo: np.ativo });
        desenharCad(); desenharLista(); desenharLanc();
      }).catch(falhou);
    }
    function desenharFeitos() {
      var box = $('eFeitos');
      if (!E.lancados.length) { box.style.display = 'none'; return; }
      box.style.display = 'block';
      box.innerHTML = '<h2>Lancados agora (' + E.lancados.length + ')</h2><div class="lista">' + E.lancados.map(function (x) {
        var d = numBr(x.dif);
        return '<div class="item" style="cursor:default"><div><div class="t">' + esc(x.descricao) + '</div><div class="s">' + esc(x.hora) +
          (x.tipo ? ' - ' + esc(x.tipo) : '') + ' - ' + esc(x.antes) + ' &rarr; ' + qtdTxt(x.depois) + ' ' + esc(x.unidade) + '</div></div><div class="dir"><div class="t" style="color:' +
          (d < 0 ? 'var(--vermelho)' : 'var(--verde)') + '">' + (d > 0 ? '+' : '') + esc(x.dif) + '</div></div></div>';
      }).join('') + '</div>' +
        '<button class="btn" id="eImprimir">Imprimir na termica da loja (' + E.lancados.length + ')</button>' +
        '<button class="btn claro" id="eLimpar">Limpar a lista</button>' +
        '<p class="mini">Tudo fica no Kardex do sistema (EST - Estoque de Materiais › Movimentacoes), com origem "App de Vendas". ' +
        'O comprovante sai com os dados gravados no Kardex.</p>';
      $('eImprimir').addEventListener('click', function () {
        var ids = E.lancados.map(function (x) { return x.movimento; }).filter(function (x) { return x > 0; });
        if (!ids.length) { toast('Nenhum ajuste para imprimir.'); return; }
        carregando(true, 'Imprimindo...');
        api('POST', '/api/estoque/imprimir', { movimentos: ids.slice().reverse() })
          .then(function (j) { carregando(false); toast(j.mensagem); }).catch(falhou);
      });
      $('eLimpar').addEventListener('click', function () {
        confirmar('Limpar a lista "Lancados agora"? (o que foi gravado continua no estoque e no Kardex)', 'Limpar', 'Voltar')
          .then(function (r) { if (r) { E.lancados = []; desenharFeitos(); } });
      });
    }
  }

  // ------------------------------------------------------------------ FISCAL (1.24.0)
  // Todas as notas da loja (NF-e, NFC-e, NFS-e); tocar na nota abre o DANFE / cupom / DANFSe.
  var F = { de: '', ate: '', tipo: '', q: '' };
  function isoData(d) { return d.getFullYear() + '-' + ('0' + (d.getMonth() + 1)).slice(-2) + '-' + ('0' + d.getDate()).slice(-2); }
  // 1.31.1: datas que saem no quadro ENTREGA / RETIRADA da Ordem de Entrega (vazias = preencher a mao)
  function camposEntrega(v) {
    return '<div style="display:flex;gap:8px;flex-wrap:wrap">' +
      '<div style="flex:1;min-width:140px"><label>Data de entrega (na Ordem)</label><input id="vdEntrega" type="date" value="' + esc(v.dataEntrega || '') + '"></div>' +
      '<div style="flex:1;min-width:140px"><label>Data de retirada (na Ordem)</label><input id="vdRetirada" type="date" value="' + esc(v.dataRetirada || '') + '"></div></div>';
  }
  function telaFiscal() {
    titulo('Fiscal');
    if (!F.ate) { var hoje = new Date(); F.ate = isoData(hoje); hoje.setDate(hoje.getDate() - 30); F.de = isoData(hoje); }
    var tipos = [['', 'Todas'], ['NFE', 'NF-e'], ['NFCE', 'NFC-e'], ['NFSE', 'NFS-e']];
    if (!F.caixa) F.caixa = isoData(new Date());
    $('tela').innerHTML =
      // 1.31.0: Relatorio de Fechamento de Caixa do dia (PDF)
      // 1.31.8: o fechamento aparece na propria tela (feito para o celular); o PDF continua para imprimir / enviar
      '<div class="card"><h2>Fechamento de caixa</h2>' +
      '<label>Dia do movimento</label><input id="fCxData" type="date" max="' + isoData(new Date()) + '" value="' + esc(F.caixa) + '">' +
      '<div class="cxAcoes"><button class="btn" id="fCxVer">Ver caixa</button>' +
      '<button class="btn claro" id="fCxPdf">PDF</button></div>' +
      '<div id="fCx"></div></div>' +
      '<div class="card"><h2>Notas emitidas</h2>' +
      '<div class="linha"><div><label>De</label><input id="fDe" type="date" value="' + esc(F.de) + '"></div>' +
      '<div><label>Ate</label><input id="fAte" type="date" value="' + esc(F.ate) + '"></div></div>' +
      '<label>Documento</label><select id="fTipo">' + tipos.map(function (t) {
        return '<option value="' + t[0] + '"' + (t[0] === F.tipo ? ' selected' : '') + '>' + t[1] + '</option>'; }).join('') + '</select>' +
      '<div class="linha" style="margin-top:8px"><div><input id="fBusca" value="' + esc(F.q) + '" placeholder="Numero, pedido, cliente, CPF/CNPJ ou chave"></div>' +
      '<button class="btn" id="fBuscar">Buscar</button></div></div>' +
      '<div class="card" id="fCard"><div id="fResumo" class="mini"></div><div id="fPulados"></div><div class="lista" id="fLista"></div></div>' +
      '<div id="fDet"></div>';
    var buscar = function () {
      F.de = $('fDe').value; F.ate = $('fAte').value; F.tipo = $('fTipo').value; F.q = $('fBusca').value.trim();
      $('fLista').innerHTML = '<div class="vazio"><span class="spin"></span></div>'; $('fResumo').textContent = '';
      api('GET', '/api/fiscal/notas?de=' + encodeURIComponent(F.de) + '&ate=' + encodeURIComponent(F.ate) +
        '&tipo=' + encodeURIComponent(F.tipo) + '&q=' + encodeURIComponent(F.q)).then(desenharNotas)
        .catch(function (e) { $('fLista').innerHTML = '<div class="aviso erro">' + esc(e.message) + '</div>'; });
    };
    $('fCxPdf').addEventListener('click', function () {
      F.caixa = $('fCxData').value;
      if (!F.caixa) { toast('Escolha o dia.'); return; }
      window.open('api/relatorio/caixa?data=' + encodeURIComponent(F.caixa) + '&t=' + encodeURIComponent(S.token), '_blank');
    });
    var verCaixa = function () {
      F.caixa = $('fCxData').value;
      if (!F.caixa) { toast('Escolha o dia.'); return; }
      $('fCx').innerHTML = '<div class="vazio"><span class="spin"></span></div>';
      api('GET', '/api/relatorio/caixa/dados?data=' + encodeURIComponent(F.caixa))
        .then(function (j) { $('fCx').innerHTML = htmlCaixa(j); })
        .catch(function (e) { $('fCx').innerHTML = '<div class="aviso erro">' + esc(e.message) + '</div>'; });
    };
    $('fCxVer').addEventListener('click', verCaixa);
    $('fCxData').addEventListener('change', function () { if ($('fCx').innerHTML) verCaixa(); });
    $('fBuscar').addEventListener('click', buscar);
    $('fTipo').addEventListener('change', buscar);
    $('fBusca').addEventListener('keydown', function (e) { if (e.key === 'Enter') buscar(); });
    buscar();
  }
  // 1.31.8: Fechamento de Caixa na tela (mesmas contas do PDF, arrumado para o celular)
  function htmlCaixa(j) {
    var NOMES = { DINHEIRO: 'Dinheiro', PIX: 'PIX', DEBITO: 'Cartão de débito', CREDITO: 'Cartão de crédito', OUTRAS: 'Outras formas' };
    var CURTO = { DINHEIRO: 'Dinheiro', PIX: 'PIX', DEBITO: 'Débito', CREDITO: 'Crédito', OUTRAS: 'Outras' };
    var r2 = function (n) { return Math.round(n * 100) / 100; };
    var pct = function (p, t) { return t > 0 ? (p * 100 / t) : 0; };
    var pctTxt = function (p) { return p.toFixed(1).replace('.', ',') + '%'; };
    var plural = function (n, um, varios) { return n + ' ' + (n === 1 ? um : varios); };
    var tot = { q: 0, v: 0 }, cred = { q: 0, v: 0 }, vista = { q: 0, v: 0 }, maior = 0, primeira = '', ultima = '';
    var formas = {}, grupos = {}, horas = {}, crediarios = [];
    (j.vendas || []).slice().sort(function (a, b) { return a.hora < b.hora ? -1 : a.hora > b.hora ? 1 : a.pedido - b.pedido; })
      .forEach(function (v) {
        var val = Number(v.valor || 0), gk = v.grupoOrdem + '|' + v.grupo;
        tot.q++; tot.v += val;
        var g = grupos[gk] || (grupos[gk] = { nome: v.grupo, ordem: v.grupoOrdem, gaveta: false, vendas: 0, formas: {}, vista: 0, cred: 0, total: 0, dinQ: 0 });
        g.gaveta = g.gaveta || v.gaveta; g.vendas++; g.total += val;
        if (v.forma === 'CREDIARIO') { cred.q++; cred.v += val; g.cred += val; crediarios.push(v); return; }
        vista.q++; vista.v += val; g.vista += val;
        g.formas[v.forma] = (g.formas[v.forma] || 0) + val;
        if (v.forma === 'DINHEIRO') g.dinQ++;
        var f = formas[v.forma] || (formas[v.forma] = { q: 0, v: 0 }); f.q++; f.v += val;
        if (val > maior) maior = val;
        if (v.hora) {
          if (!primeira) primeira = v.hora; ultima = v.hora;
          var h = v.hora.substring(0, 2), hh = horas[h] || (horas[h] = { q: 0, v: 0 }); hh.q++; hh.v += val;
        }
      });
    var dia = new Date(j.data + 'T12:00:00');
    var semana = ['domingo', 'segunda-feira', 'terça-feira', 'quarta-feira', 'quinta-feira', 'sexta-feira', 'sábado'][dia.getDay()];
    var linha = function (d, n, extra) { return '<div class="cxLinha' + (extra || '') + '"><div class="d">' + d + '</div><div class="n">' + n + '</div></div>'; };
    var h = '<div class="cxDia">Movimento de ' + esc(j.data.split('-').reverse().join('/')) + ' (' + semana + ')</div>';

    if (!tot.q) return h + '<div class="vazio">Nenhuma venda neste dia.</div>';

    // cartoes
    h += '<div class="cxCartoes">' +
      '<div class="cxCartao"><div class="r">Total do dia</div><div class="v">' + moeda(tot.v) + '</div><div class="s">' + plural(tot.q, 'venda', 'vendas') + '</div></div>' +
      '<div class="cxCartao neg"><div class="r">(–) Crediário</div><div class="v">' + moeda(cred.v) + '</div><div class="s">' + plural(cred.q, 'venda a prazo', 'vendas a prazo') + '</div></div>' +
      '<div class="cxCartao destaque"><div class="r">Subtotal à vista</div><div class="v">' + moeda(vista.v) + '</div><div class="s">' + plural(vista.q, 'venda', 'vendas') + '</div></div>' +
      '<div class="cxCartao"><div class="r">Ticket médio à vista</div><div class="v">' + moeda(vista.q ? vista.v / vista.q : 0) + '</div><div class="s">maior venda ' + moeda(maior) + '</div></div>' +
      '</div>';

    // formas de pagamento
    var fs = Object.keys(formas).sort(function (a, b) { return formas[b].v - formas[a].v; });
    h += '<h2>Recebido à vista por forma</h2>';
    if (!fs.length) h += '<div class="mini">Nenhuma venda à vista no dia.</div>';
    fs.forEach(function (k) {
      var p = pct(formas[k].v, vista.v);
      h += '<div class="cxLinha"><div class="d">' + esc(NOMES[k] || k) + ' <span class="mini">(' + formas[k].q + ')</span>' +
        '<div class="cxBarra"><i style="width:' + Math.max(1, Math.round(p)) + '%"></i></div></div>' +
        '<div class="n">' + moeda(formas[k].v) + '<div class="mini">' + pctTxt(p) + '</div></div></div>';
    });
    h += '<div class="cxBanda"><span>Subtotal à vista</span><span>' + moeda(vista.v) + '</span></div>';

    // por caixa
    var gs = Object.keys(grupos).map(function (k) { return grupos[k]; })
      .sort(function (a, b) { return a.ordem !== b.ordem ? a.ordem - b.ordem : (a.nome < b.nome ? -1 : 1); });
    h += '<h2 style="margin-top:16px">Movimento por ' + esc(String(j.rotuloGrupo || 'caixa').toLowerCase()) + '</h2>';
    gs.forEach(function (g) {
      h += '<div class="cxGrupo"><div class="cab"><span>' + esc(g.nome) + '</span><span>' + moeda(g.total) + '</span></div>' +
        '<div class="mini">' + plural(g.vendas, 'venda', 'vendas') + ' · à vista ' + moeda(g.vista) +
        (g.cred > 0 ? ' · crediário ' + moeda(g.cred) : '') + '</div>';
      var ks = ['DINHEIRO', 'PIX', 'DEBITO', 'CREDITO'];
      if (g.formas.OUTRAS) ks.push('OUTRAS');
      if (g.vista > 0) {
        h += '<div class="cxFormas">' + ks.map(function (k) {
          return '<div><b>' + CURTO[k] + '</b>' + (g.formas[k] ? moeda(g.formas[k]).replace('R$ ', '') : '–') + '</div>'; }).join('') + '</div>';
      }
      h += '</div>';
    });

    // dinheiro na gaveta
    var gav = gs.filter(function (g) { return g.gaveta || g.formas.DINHEIRO; });
    if (gav.length) {
      var dinT = 0, dinQ = 0;
      h += '<h2 style="margin-top:16px">Dinheiro na gaveta</h2>';
      gav.forEach(function (g) {
        dinT += g.formas.DINHEIRO || 0; dinQ += g.dinQ;
        h += linha(esc(g.nome) + ' <span class="mini">(' + plural(g.dinQ, 'venda', 'vendas') + ')</span>', moeda(g.formas.DINHEIRO || 0));
      });
      h += linha('Total em dinheiro <span class="mini">(' + dinQ + ')</span>', moeda(dinT), ' tot');
      if ((j.notasGaveta || []).length) h += '<p class="mini">' + esc(j.notasGaveta.join(' ')) + '</p>';
    }

    // crediario
    if (crediarios.length) {
      h += '<h2 style="margin-top:16px">Crediário (a receber)</h2>';
      crediarios.forEach(function (v) {
        h += linha('<b>' + esc(v.cliente || 'Consumidor') + '</b><div class="mini">Pedido ' + v.pedido + ' · ' + esc((v.hora || '').substring(0, 5)) +
          ' · ' + esc(v.origem) + (v.vendedor ? ' · ' + esc(v.vendedor) : '') + '</div>', moeda(v.valor));
      });
      h += linha('Total no crediário', moeda(cred.v), ' tot');
    }

    // ocorrencias
    if ((j.ocorrencias || []).length || j.canceladosQtd) {
      h += '<h2 style="margin-top:16px">Ocorrências do dia</h2>';
      (j.ocorrencias || []).forEach(function (o) { h += '<div class="cxOco"><b>' + esc(o.titulo) + '</b>' + esc(o.texto) + '</div>'; });
      if (!(j.ocorrencias || []).length) h += '<div class="mini">' + plural(j.canceladosQtd, 'pedido cancelado', 'pedidos cancelados') + ' (' + moeda(j.canceladosValor) + ').</div>';
    }

    // por hora
    var hs = Object.keys(horas).sort();
    if (hs.length) {
      var maxH = 0, pico = '';
      hs.forEach(function (k) { if (horas[k].v > maxH) { maxH = horas[k].v; pico = k; } });
      h += '<h2 style="margin-top:16px">Vendas à vista por hora</h2>';
      hs.forEach(function (k) {
        h += '<div class="cxLinha"><div class="d">' + k + 'h <span class="mini">(' + horas[k].q + ')</span>' +
          '<div class="cxBarra"><i style="width:' + Math.max(1, Math.round(pct(horas[k].v, maxH))) + '%"></i></div></div>' +
          '<div class="n">' + moeda(horas[k].v) + '</div></div>';
      });

      // indicadores
      var cartoes = (formas.DEBITO ? formas.DEBITO.v : 0) + (formas.CREDITO ? formas.CREDITO.v : 0);
      var pixDin = (formas.PIX ? formas.PIX.v : 0) + (formas.DINHEIRO ? formas.DINHEIRO.v : 0);
      h += '<h2 style="margin-top:16px">Indicadores</h2>' +
        linha('Primeira / última venda à vista', esc(primeira.substring(0, 5)) + ' / ' + esc(ultima.substring(0, 5))) +
        linha('Horário de pico', pico + 'h (' + moeda(maxH) + ')') +
        linha('Participação do crediário', pctTxt(pct(cred.v, tot.v))) +
        linha('Participação à vista', pctTxt(pct(vista.v, tot.v))) +
        linha('Recebido em cartões', moeda(r2(cartoes))) +
        linha('Recebido em PIX + dinheiro', moeda(r2(pixDin))) +
        (j.nfeAtivas != null ? linha('NF-e (modelo 55) ativas', j.nfeAtivas) : '') +
        linha('Pedidos cancelados', j.canceladosQtd ? j.canceladosQtd + ' (' + moeda(j.canceladosValor) + ')' : '0');
    }
    h += '<p class="mini" style="margin-top:10px">Pedidos cancelados não entram nos valores. Para imprimir ou enviar, use o PDF.</p>';
    return h;
  }
  function desenharNotas(j) {
    F.ult = j;
    $('fDet').innerHTML = ''; $('fCard').style.display = '';
    var notas = j.notas || [];
    // 1.29.0: numeros que faltam na sequencia (nem nota, nem inutilizacao)
    $('fPulados').innerHTML = (j.pulados || []).map(function (p) {
      var ns = p.numeros || [];
      return '<div class="aviso atencao">' + esc(p.tipoTexto) + ' serie ' + esc(p.serie) + ': ' + ns.length +
        ' numero(s) pulado(s) - ' + esc(ns.slice(0, 30).join(', ')) + (ns.length > 30 ? '...' : '') +
        '\nInutilize na SEFAZ ou confira se a nota foi emitida por outro programa.</div>';
    }).join('');
    $('fResumo').innerHTML = '<b>' + notas.length + '</b> nota(s) de ' + esc(j.de) + ' a ' + esc(j.ate) +
      ' - <span style="color:var(--verde)">autorizadas ' + j.autorizadas + ' (' + moeda(j.valorAutorizadas) + ')</span>' +
      (j.canceladas ? ' - canceladas ' + j.canceladas : '') +
      (j.outras ? ' - <span style="color:var(--vermelho)">rejeitadas / pendentes ' + j.outras + '</span>' : '') +
      (j.cortou ? '<br>Mostrando as 500 mais recentes: diminua o periodo ou use a busca.' : '');
    if (!notas.length) { $('fLista').innerHTML = '<div class="vazio">Nenhuma nota no periodo.</div>'; return; }
    $('fLista').innerHTML = notas.map(function (n, i) {
      return '<div class="item" data-n="' + i + '"><div><div class="t"><span class="tag doc">' + esc(n.tipoTexto) + '</span>' +
        (n.numero ? 'n&ordm; ' + esc(n.numero) : 'sem numero') + (n.serie ? ' <span class="mini">serie ' + esc(n.serie) + '</span>' : '') + '</div>' +
        '<div class="s">' + esc(n.data) + (n.pedido ? ' - pedido ' + esc(n.pedido) : '') + (n.homologacao ? ' - HOMOLOGACAO' : '') + '</div>' +
        '<div class="s">' + esc(n.cliente || (n.documento ? fmtDoc(n.documento) : 'Sem destinatario')) +
        (n.cliente && n.documento ? ' - ' + esc(fmtDoc(n.documento)) : '') + '</div>' +
        (n.loja ? '<div class="s">Emitida por: <b>' + esc(n.loja) + '</b>' + (n.origem ? ' - ' + esc(n.origem) : '') + '</div>' : '') +
        (n.formaDiferente ? '<div class="s" style="color:var(--laranja)">Forma na nota: ' + esc(n.formaNota) + ' / na venda: ' + esc(n.formaVenda) + '</div>' : '') +
        (n.status !== 'AUTORIZADA' && n.mensagem ? '<div class="s">' + esc(n.mensagem.length > 140 ? n.mensagem.substring(0, 140) + '...' : n.mensagem) + '</div>' : '') +
        '</div><div class="dir"><div class="t">' + moeda(n.valor) + '</div><span class="tag ' + esc(n.status) + '">' + esc(n.status) + '</span></div></div>';
    }).join('');
    $('fLista').querySelectorAll('.item').forEach(function (el) {
      el.addEventListener('click', function () { detalheNota(notas[parseInt(el.getAttribute('data-n'), 10)]); });
    });
  }

  // 1.29.0: detalhe da nota - loja, origem, forma, chave, DANFE e consulta da chave na SEFAZ
  function detalheNota(n) {
    var temChave = n.chave && n.chave.length === 44 && (n.tipo === 'NFE' || n.tipo === 'NFCE');
    var temDanfe = n.status === 'AUTORIZADA' || n.status === 'CANCELADA';
    var lin = function (r, v) { return v ? '<div class="s"><span class="mini">' + r + '</span> ' + v + '</div>' : ''; };
    var on = function (id, fn) { if ($(id)) $(id).addEventListener('click', fn); };
    $('fCard').style.display = 'none';
    $('fDet').innerHTML = '<div class="card"><h2><span class="tag doc">' + esc(n.tipoTexto) + '</span>' +
      (n.numero ? 'n&ordm; ' + esc(n.numero) : 'sem numero') + (n.serie ? ' <span class="mini">serie ' + esc(n.serie) + '</span>' : '') +
      ' <span class="tag ' + esc(n.status) + '">' + esc(n.status) + '</span></h2>' +
      lin('Loja emitente:', esc(n.loja || '') + (n.lojaCnpj ? ' - ' + esc(fmtDoc(n.lojaCnpj)) : '')) +
      lin('Origem:', esc(n.origem || '')) +
      lin('Data:', esc(n.data || '')) +
      lin('Pedido:', n.pedido ? esc(n.pedido) : '') +
      lin('Destinatario:', esc(n.cliente || 'Sem destinatario') + (n.documento ? ' - ' + esc(fmtDoc(n.documento)) : '')) +
      lin('Valor:', '<b>' + moeda(n.valor) + '</b>') +
      lin('Forma na nota:', esc(n.formaNota || '')) +
      lin('Forma na venda:', esc(n.formaVenda || '')) +
      (n.formaDiferente ? '<div class="aviso atencao">A forma de pagamento da nota e diferente da venda.</div>' : '') +
      (n.mensagem ? '<div class="aviso ' + (n.status === 'AUTORIZADA' ? 'bom' : 'erro') + '">' + esc(n.mensagem) + '</div>' : '') +
      (n.chave ? '<label>Chave de acesso</label><div class="chave" id="fChave">' + esc(n.chave) + '</div>' : '') +
      '<div id="fSefaz"></div>' +
      (temChave ? '<button class="btn" id="fConsultar" style="margin-top:8px">Consultar na SEFAZ</button>' : '') +
      (temDanfe ? '<button class="btn claro" id="fDanfe" style="margin-top:8px">Abrir ' + (n.tipo === 'NFCE' ? 'cupom' : n.tipo === 'NFSE' ? 'DANFSe' : 'DANFE') + '</button>' : '') +
      (n.chave ? '<button class="btn claro" id="fCopiar" style="margin-top:8px">Copiar chave</button>' : '') +
      '<button class="btn claro" id="fVoltar" style="margin-top:8px">&larr; Voltar a lista</button></div>';
    window.scrollTo(0, 0);
    on('fVoltar', function () { desenharNotas(F.ult); });
    on('fDanfe', function () {
      window.open('api/fiscal/danfe?tipo=' + encodeURIComponent(n.tipo) + '&chave=' + encodeURIComponent(n.chave) +
        '&id=' + n.id + '&t=' + encodeURIComponent(S.token), '_blank');
    });
    on('fCopiar', function () {
      if (navigator.clipboard && window.isSecureContext) navigator.clipboard.writeText(n.chave).then(function () { toast('Chave copiada.'); });
      else { var r = document.createRange(); r.selectNodeContents($('fChave')); var s = getSelection(); s.removeAllRanges(); s.addRange(r);
        try { document.execCommand('copy'); toast('Chave copiada.'); } catch (e) { toast('Selecione e copie a chave.'); } }
    });
    on('fConsultar', function () {
      var b = $('fConsultar'); b.disabled = true; b.textContent = 'Consultando...';
      $('fSefaz').innerHTML = '';
      api('GET', '/api/fiscal/sefaz?chave=' + encodeURIComponent(n.chave)).then(function (r) {
        var cls = r.situacao === 'AUTORIZADA' ? 'bom' : r.situacao === 'SEM RESPOSTA' || r.situacao === 'OUTRA' ? 'atencao' : 'erro';
        var igual = r.situacao === n.status || (r.situacao === 'NAO CONSTA NA SEFAZ' && n.status !== 'AUTORIZADA' && n.status !== 'CANCELADA');
        $('fSefaz').innerHTML = '<div class="aviso ' + cls + '"><b>SEFAZ: ' + esc(r.situacao) + '</b>' +
          (r.cStat ? ' (' + esc(r.cStat) + ')' : '') + (r.motivo ? '\n' + esc(r.motivo) : '') +
          (r.protocolo ? '\nProtocolo: ' + esc(r.protocolo) : '') + (r.dataAutorizacao ? '\nEm: ' + esc(r.dataAutorizacao) : '') +
          (!igual && r.situacao !== 'SEM RESPOSTA' ? '\nATENCAO: no sistema esta ' + esc(n.status) + '.' : '') + '</div>';
      }).catch(function (e) { $('fSefaz').innerHTML = '<div class="aviso erro">' + esc(e.message) + '</div>'; })
        .then(function () { b.disabled = false; b.textContent = 'Consultar na SEFAZ'; });
    });
  }

  function sair(expirou) {
    if (!expirou && S.token) api('POST', '/api/logout', {}).catch(function () {});
    S.token = ''; guardar('appvendas.sessao', null);
    if (expirou) toast('Sessao expirada. Entre de novo.');
    location.hash = ''; render();
  }

  // ------------------------------------------------------------------ LOGIN
  function entrou(j) {
    S.token = j.token; S.usuario = j.usuario; S.admin = j.admin; S.empresa = j.empresa || ''; S.formas = j.formas || [];
    S.enviarEmailPadrao = j.enviarEmailPadrao !== false;
    S.naturezas = j.naturezas || []; S.naturezaPadrao = j.naturezaPadrao || ''; S.natureza = ''; S.forma = '';
    guardar('appvendas.sessao', JSON.stringify({ token: S.token, usuario: S.usuario, admin: S.admin, empresa: S.empresa,
      formas: S.formas, enviarEmailPadrao: S.enviarEmailPadrao, naturezas: S.naturezas, naturezaPadrao: S.naturezaPadrao }));
    guardar('appvendas.usuario', S.usuario);
  }

  function telaLogin() {
    titulo('App de Vendas');
    if (PAINEL) {
      $('tela').innerHTML = '<div class="card"><h2>Conectando com a loja...</h2><p class="mini" id="lInfo"><span class="spin"></span> ' +
        'Entrando pelo Painel de Gestao.</p><button class="btn" id="lDeNovo" style="display:none">Tentar de novo</button></div>';
      var tentar = function () {
        $('lDeNovo').style.display = 'none';
        api('POST', '/api/login', {}).then(function (j) {
          var h = location.hash; entrou(j); if (h && h.length > 1) render(); else ir('vendas');
        }).catch(function (e) { $('lInfo').textContent = e.message; $('lDeNovo').style.display = 'block'; });
      };
      $('lDeNovo').addEventListener('click', tentar);
      tentar();
      return;
    }
    $('tela').innerHTML =
      '<div class="card"><h2>Entrar</h2>' +
      '<label>Usuario do sistema</label><input id="lUsu" autocomplete="username" autocapitalize="none">' +
      '<label>Senha</label><input id="lSenha" type="password" autocomplete="current-password">' +
      '<button class="btn" id="lEntrar">Entrar</button>' +
      '<p class="mini" id="lInfo"></p></div>';
    var u = lerGuardado('appvendas.usuario'); if (u) $('lUsu').value = u;
    api('GET', '/api/status').then(function (j) {
      mostrarVersao(j.versao);
      if (j.empresa) $('lInfo').textContent = 'Conectado ao sistema: ' + j.empresa + (j.versao ? ' - versao ' + j.versao : '');
    })
      .catch(function (e) { $('lInfo').textContent = e.message; });
    function entrar() {
      carregando(true, 'Entrando...');
      api('POST', '/api/login', { usuario: $('lUsu').value.trim(), senha: $('lSenha').value }).then(function (j) {
        carregando(false);
        entrou(j);
        ir('vendas');
      }).catch(falhou);
    }
    $('lEntrar').addEventListener('click', entrar);
    $('lSenha').addEventListener('keydown', function (e) { if (e.key === 'Enter') entrar(); });
  }

  // ------------------------------------------------------------------ LISTA DE VENDAS
  function telaVendas() {
    var todas = S.admin && lerGuardado('appvendas.todas') !== '0';
    titulo((todas ? 'Pedidos de todos' : 'Meus pedidos') + (S.empresa ? ' - ' + S.empresa : ''));
    $('tela').innerHTML =
      '<button class="btn verde" id="vNova">+ Novo pedido</button>' +
      (S.admin ? '<label class="check"><input type="checkbox" id="vTodas"' + (todas ? ' checked' : '') + '> Ver pedidos de todos os vendedores</label>'
               : '<p class="mini">Seus pedidos ficam aguardando o administrador faturar (emitir a nota).</p>') +
      '<div class="card lista" id="vLista" style="margin-top:12px"><div class="vazio"><span class="spin"></span></div></div>';
    $('vNova').addEventListener('click', function () { ir('nova'); });
    if ($('vTodas')) $('vTodas').addEventListener('change', function () { guardar('appvendas.todas', this.checked ? '1' : '0'); render(); });
    api('GET', '/api/vendas' + (S.admin ? (todas ? '?todas=1' : '?todas=0') : '')).then(function (j) {
      if (!j.vendas.length) { $('vLista').innerHTML = '<div class="vazio">Nenhum pedido ainda.</div>'; return; }
      $('vLista').innerHTML = j.vendas.map(function (v) {
        return '<div class="item" data-id="' + v.id + '"><div><div class="t">#' + v.id + ' - ' + esc(v.cliente) + '</div>' +
          (v.documento ? '<div class="s">' + (v.documento.length === 14 ? 'CNPJ ' : 'CPF ') + esc(fmtDoc(v.documento)) + '</div>' : '') +
          '<div class="s">' + esc(v.criado) + (todas ? ' - ' + esc(v.operador) : '') + (v.numero ? ' - NF-e ' + v.numero : '') + '</div></div>' +
          '<div class="dir"><div class="t">' + moeda(v.total) + '</div><span class="tag ' + esc(v.status) + '">' + esc(v.statusTexto) + '</span></div></div>';
      }).join('');
      $('vLista').querySelectorAll('.item').forEach(function (el) { el.addEventListener('click', function () { ir('venda/' + el.getAttribute('data-id')); }); });
    }).catch(function (e) { $('vLista').innerHTML = '<div class="aviso erro">' + esc(e.message) + '</div>'; });
  }

  // ------------------------------------------------------------------ CLIENTES (cadastro pelo CNPJ)
  function telaClientes() {
    titulo('Clientes');
    $('tela').innerHTML =
      '<div class="card"><h2>Cadastrar pelo CNPJ</h2>' +
      '<p class="mini">Digite o CNPJ: o sistema consulta Receita Federal, IBGE e SEFAZ e cadastra o cliente.</p>' +
      '<div class="linha"><div><label>CNPJ ou CPF</label><input id="cDoc" inputmode="numeric" placeholder="00.000.000/0000-00"></div>' +
      '<button class="btn verde" id="cConsultar">Cadastrar</button></div>' +
      '<div id="cResultado"></div></div>' +
      '<div class="card"><h2>Procurar cliente</h2>' +
      '<div class="linha"><div><input id="cBusca" placeholder="Nome, CNPJ/CPF ou codigo"></div><button class="btn" id="cProcurar">Procurar</button></div>' +
      '<div class="lista" id="cLista"></div></div>';
    var doc = $('cDoc');
    doc.addEventListener('input', function () {
      var d = dig(doc.value);
      if (d.length === 14) doc.value = fmtDoc(d);
    });
    doc.addEventListener('keydown', function (e) { if (e.key === 'Enter') consultar(); });
    $('cConsultar').addEventListener('click', consultar);
    $('cProcurar').addEventListener('click', procurar);
    $('cBusca').addEventListener('keydown', function (e) { if (e.key === 'Enter') procurar(); });

    function consultar() {
      var d = dig(doc.value);
      if (d.length !== 14 && d.length !== 11) { toast('Digite o CNPJ (14 numeros) ou CPF (11 numeros).'); return; }
      $('cResultado').innerHTML = etapas({ banco: null, receita: null, ibge: null, sefaz: null, sintegra: null }, true);
      $('cConsultar').disabled = true;
      api('POST', '/api/clientes/consultar', { documento: d }).then(function (j) {
        $('cConsultar').disabled = false;
        var html = etapas(j.consultas || {}, false);
        if (j.ok && j.cliente) {
          html += '<div class="aviso bom"><b>' + esc(j.mensagem) + '</b></div>' + resumoCliente(j.cliente) +
            '<button class="btn verde" id="cVender">Vender para este cliente</button>' +
            '<button class="btn claro" id="cFicha">Ver / corrigir ficha</button>';
        } else if (j.precisaCadastroManual) {
          html += '<div class="aviso atencao">' + esc(j.mensagem) + '</div><button class="btn" id="cManual">Preencher ficha</button>';
        } else {
          html += '<div class="aviso erro">' + esc(j.mensagem) + '</div>';
        }
        $('cResultado').innerHTML = html;
        ligarSintegra();
        if ($('cVender')) $('cVender').addEventListener('click', function () { S.cliente = j.cliente; ir('nova'); });
        if ($('cFicha')) $('cFicha').addEventListener('click', function () { ir('cliente/' + j.cliente.id); });
        if ($('cManual')) $('cManual').addEventListener('click', function () { S.novoDoc = d; ir('cliente/0'); });
      }).catch(function (e) { $('cConsultar').disabled = false; $('cResultado').innerHTML = '<div class="aviso erro">' + esc(e.message) + '</div>'; });
    }

    function procurar() {
      $('cLista').innerHTML = '<div class="vazio"><span class="spin"></span></div>';
      api('GET', '/api/clientes?q=' + encodeURIComponent($('cBusca').value.trim())).then(function (j) {
        if (!j.clientes.length) { $('cLista').innerHTML = '<div class="vazio">Nenhum cliente encontrado.</div>'; return; }
        $('cLista').innerHTML = j.clientes.map(function (c) {
          return '<div class="item" data-id="' + c.id + '"><div><div class="t">' + esc(c.nome) + '</div><div class="s">' +
            esc(fmtDoc(c.documento)) + ' - ' + esc(c.cidade) + '</div></div><div class="dir s">#' + c.id + '</div></div>';
        }).join('');
        $('cLista').querySelectorAll('.item').forEach(function (el) { el.addEventListener('click', function () { ir('cliente/' + el.getAttribute('data-id')); }); });
      }).catch(function (e) { $('cLista').innerHTML = '<div class="aviso erro">' + esc(e.message) + '</div>'; });
    }
  }

  var NOMES_ETAPAS = { banco: 'Cadastro (banco)', receita: 'Receita Federal', ibge: 'IBGE (municipio)', sefaz: 'SEFAZ (cadastro ICMS)', sintegra: 'Sintegra' };
  function etapas(c, esperando) {
    return '<div style="margin-top:10px">' + Object.keys(NOMES_ETAPAS).map(function (k) {
      var e = c[k];
      var cls = esperando ? 'esp' : !e ? 'esp' : e.ok ? 'ok' : (k === 'receita' ? 'err' : 'nok');
      var simb = esperando ? '<span class="spin"></span>' : !e ? '-' : e.ok ? '&#10003;' : '!';
      var msg = esperando ? 'consultando...' : !e ? 'nao consultado' : e.mensagem;
      var link = !esperando && k === 'sintegra' && e && e.url ? ' <a href="#" class="lnkSintegra" data-url="' + esc(e.url) + '">abrir</a>' : '';
      return '<div class="etapa"><div class="bola ' + cls + '">' + simb + '</div><div><b>' + NOMES_ETAPAS[k] + '</b><small>' + esc(msg) + link + '</small></div></div>';
    }).join('') + '</div>';
  }
  function ligarSintegra() {
    document.querySelectorAll('.lnkSintegra').forEach(function (a) {
      a.addEventListener('click', function (ev) { ev.preventDefault(); window.open(a.getAttribute('data-url'), '_blank'); });
    });
  }
  function resumoCliente(c) {
    var p = c.pendencias || [];
    return '<div style="margin-top:8px"><div class="t" style="font-weight:700">' + esc(c.nome) + '</div>' +
      '<div class="mini">' + esc(fmtDoc(c.documento)) + (c.ie ? ' - IE ' + esc(c.ie) : '') + '</div>' +
      '<div class="mini">' + esc(c.endereco) + ' - ' + esc(c.bairro) + ' - ' + esc(c.cidade) + '/' + esc(c.uf) + ' - CEP ' + esc(c.cep) + '</div>' +
      '<div class="mini">IBGE ' + esc(c.ibge || '-') + ' - ' + esc(c.email || 'sem e-mail') + '</div>' +
      (p.length ? '<div class="aviso atencao">Falta para a NF-e: ' + esc(p.join(', ')) + '</div>' : '') + '</div>';
  }

  // ------------------------------------------------------------------ FICHA DO CLIENTE
  var CAMPOS = [['nome', 'Nome / Razao social'], ['documento', 'CPF / CNPJ'], ['ie', 'Inscricao estadual (ou ISENTO)'], ['email', 'E-mail (para enviar a nota)'],
    ['telefone', 'Telefone'], ['cep', 'CEP'], ['endereco', 'Endereco (rua, numero)'], ['complemento', 'Complemento'], ['bairro', 'Bairro'],
    ['cidade', 'Cidade'], ['uf', 'UF'], ['ibge', 'Codigo IBGE (preenche sozinho pelo CEP)']];
  function telaFicha(id) {
    titulo(id ? 'Cliente #' + id : 'Novo cliente');
    $('tela').innerHTML = '<div class="card" id="fCard"><div class="vazio"><span class="spin"></span></div></div>';
    var carregar = id ? api('GET', '/api/clientes/' + id).then(function (j) { return j.cliente; })
                      : Promise.resolve({ documento: S.novoDoc || '', pendencias: [] });
    carregar.then(function (c) {
      var soLeitura = !!id && !S.admin;   // operador cadastra, mas so o administrador altera
      $('fCard').innerHTML = '<h2>Ficha do cliente</h2>' + CAMPOS.map(function (f) {
        var tipo = f[0] === 'email' ? 'email' : (f[0] === 'cep' || f[0] === 'documento' || f[0] === 'ibge') ? 'text" inputmode="numeric' : 'text';
        return '<label>' + f[1] + '</label><input id="f_' + f[0] + '" type="' + tipo + '" value="' + esc(f[0] === 'documento' ? fmtDoc(c[f[0]]) : c[f[0]]) + '"' +
          (soLeitura ? ' readonly' : '') + '>';
      }).join('') +
        ((c.pendencias || []).length ? '<div class="aviso atencao">Falta para a NF-e: ' + esc(c.pendencias.join(', ')) + '</div>' : '') +
        (soLeitura ? '<p class="mini">So o administrador altera os dados do cliente.</p>' : '<button class="btn" id="fSalvar">Salvar ficha</button>') +
        (id ? '<button class="btn verde" id="fVender">Vender para este cliente</button>' : '');
      $('f_uf').maxLength = 2;
      if ($('fSalvar')) $('fSalvar').addEventListener('click', function () {
        var dados = {};
        CAMPOS.forEach(function (f) { dados[f[0]] = $('f_' + f[0]).value.trim(); });
        dados.uf = dados.uf.toUpperCase();
        carregando(true, 'Salvando...');
        api(id ? 'PUT' : 'POST', id ? '/api/clientes/' + id : '/api/clientes', dados).then(function (j) {
          carregando(false); toast(j.mensagem); S.novoDoc = '';
          if (S.cliente && S.cliente.id === j.cliente.id) S.cliente = j.cliente;
          if (!id) ir('cliente/' + j.cliente.id); else render();
        }).catch(falhou);
      });
      if ($('fVender')) $('fVender').addEventListener('click', function () { S.cliente = c; ir('nova'); });
    }).catch(function (e) { $('fCard').innerHTML = '<div class="aviso erro">' + esc(e.message) + '</div>'; });
  }

  // ------------------------------------------------------------------ NOVA VENDA
  function telaNovaVenda() {
    titulo('Nova venda');
    if (!S.forma || S.formas.indexOf(S.forma) < 0) S.forma = S.formas[0] || 'DINHEIRO';
    if (!S.natureza) S.natureza = S.naturezaPadrao || (S.naturezas[0] ? S.naturezas[0].codigo : '');
    var c = S.cliente;
    $('tela').innerHTML =
      '<div class="card"><h2>1. Cliente</h2>' +
      (c ? resumoCliente(c) + '<button class="btn claro" id="nTrocar">Trocar cliente</button>'
         : '<div class="linha"><div><input id="nBusca" placeholder="Nome, CNPJ/CPF ou codigo"></div><button class="btn" id="nProcurar">Procurar</button></div>' +
           '<div class="lista" id="nClientes"></div><button class="btn claro" id="nCadastrar">Cadastrar cliente novo pelo CNPJ</button>') +
      '</div>' +
      // 1.24.1: tela dividida - produtos na esquerda, itens da venda (com valor e total) na direita
      '<div class="card"><h2>2. Produtos</h2><div class="divide">' +
      '<div class="col-prod"><div class="linha busca"><div><input id="nProd" placeholder="Descricao, codigo ou EAN"></div><button class="btn" id="nBuscaProd">Buscar</button></div>' +
      '<div class="lista" id="nProdutos"><div class="vazio">Busque o produto e toque nele para incluir.</div></div></div>' +
      '<div class="col-itens"><div id="nCarrinho"></div><div class="subtotal" id="nSubtotal"></div></div>' +
      '</div></div>' +
      '<div class="card"><h2>3. Natureza e pagamento</h2>' +
      (S.naturezas.length ? '<label>Natureza da operacao</label><select id="nNatureza">' +
        S.naturezas.map(function (n) { return '<option value="' + esc(n.codigo) + '"' + (n.codigo === S.natureza ? ' selected' : '') + '>' +
          esc(n.descricao) + '</option>'; }).join('') + '</select>' +
        '<p class="mini">Cliente de outro estado: o sistema usa o CFOP 6xxx sozinho.</p>' : '') +
      '<label>Forma de pagamento</label><select id="nForma">' +
      S.formas.map(function (f) { return '<option' + (f === S.forma ? ' selected' : '') + '>' + esc(f) + '</option>'; }).join('') + '</select>' +
      // 1.30.0: crediario - vencimento que sai na nota (padrao: dia da emissao)
      '<div id="nVencBox"><label>Vencimento do crediario (sai na nota)</label>' +
      '<input id="nVenc" type="date" min="' + isoData(new Date()) + '" value="' + esc(S.venc || isoData(new Date())) + '">' +
      '<p class="mini">Padrao: vence no dia da emissao da nota. Mude so se for a prazo.</p></div>' +
      '<label>Observacao (opcional)</label><input id="nObs" maxlength="200" value="' + esc(S.obs) + '">' +
      '<div class="total" id="nTotal"></div>' +
      '<button class="btn verde" id="nGravar">Gravar pre-venda</button></div>';

    if (c) {
      $('nTrocar').addEventListener('click', function () { S.cliente = null; render(); });
    } else {
      $('nProcurar').addEventListener('click', procurarCliente);
      $('nBusca').addEventListener('keydown', function (e) { if (e.key === 'Enter') procurarCliente(); });
      $('nCadastrar').addEventListener('click', function () { ir('clientes'); });
    }
    $('nBuscaProd').addEventListener('click', buscarProduto);
    $('nProd').addEventListener('keydown', function (e) { if (e.key === 'Enter') buscarProduto(); });
    var verVenc = function () { $('nVencBox').style.display = $('nForma').value === 'CREDIARIO' ? '' : 'none'; };
    $('nForma').addEventListener('change', function () { S.forma = this.value; verVenc(); });
    $('nVenc').addEventListener('change', function () { S.venc = this.value; });
    verVenc();
    if ($('nNatureza')) $('nNatureza').addEventListener('change', function () { S.natureza = this.value; });
    $('nObs').addEventListener('input', function () { S.obs = this.value; });
    $('nGravar').addEventListener('click', gravar);
    desenharCarrinho();

    function procurarCliente() {
      $('nClientes').innerHTML = '<div class="vazio"><span class="spin"></span></div>';
      api('GET', '/api/clientes?q=' + encodeURIComponent($('nBusca').value.trim())).then(function (j) {
        if (!j.clientes.length) { $('nClientes').innerHTML = '<div class="vazio">Nenhum cliente. Cadastre pelo CNPJ.</div>'; return; }
        $('nClientes').innerHTML = j.clientes.map(function (x) {
          return '<div class="item" data-id="' + x.id + '"><div><div class="t">' + esc(x.nome) + '</div><div class="s">' + esc(fmtDoc(x.documento)) +
            ' - ' + esc(x.cidade) + '</div></div></div>';
        }).join('');
        $('nClientes').querySelectorAll('.item').forEach(function (el) {
          el.addEventListener('click', function () {
            carregando(true);
            api('GET', '/api/clientes/' + el.getAttribute('data-id')).then(function (j2) { carregando(false); S.cliente = j2.cliente; render(); }).catch(falhou);
          });
        });
      }).catch(function (e) { $('nClientes').innerHTML = '<div class="aviso erro">' + esc(e.message) + '</div>'; });
    }

    function buscarProduto() {
      $('nProdutos').innerHTML = '<div class="vazio"><span class="spin"></span></div>';
      api('GET', '/api/produtos?q=' + encodeURIComponent($('nProd').value.trim()) + (S.cliente ? '&cliente=' + S.cliente.id : '')).then(function (j) {
        if (!j.produtos.length) { $('nProdutos').innerHTML = '<div class="vazio">Nenhum produto encontrado.</div>'; return; }
        $('nProdutos').innerHTML = j.produtos.map(function (p, i) {
          // 1.27.0: inativo / de outra loja vem vermelho riscado, com o motivo, e nao entra na venda
          if (p.oculto) return '<div class="item inativo" data-oculto="' + i + '"><div><div class="t">' + esc(p.descricao) + '</div>' +
            '<div style="margin:2px 0"><span class="tag INATIVO">' + esc(p.oculto) + '</span></div>' +
            '<div class="s">Cod ' + esc(p.codigo || p.controle) + ' - ' + esc(p.unidade) + ' - estoque ' + qtdTxt(p.estoque) + '</div></div>' +
            '<div class="dir"><div class="t">' + moeda(p.preco) + '</div></div></div>';
          return '<div class="item" data-i="' + i + '"><div><div class="t">' + esc(p.descricao) + '</div><div class="s">Cod ' + esc(p.codigo || p.controle) +
            ' - ' + esc(p.unidade) + ' - estoque ' + qtdTxt(p.estoque) + (p.ncmOk ? '' : ' - <b style="color:var(--vermelho)">SEM NCM</b>') + '</div>' +
            textoEquipamento(p.equipamento, true) +
            (p.codigoCliente ? '<div class="s">Cod. do cliente: <b>' + esc(p.codigoCliente) + '</b></div>' : '') + '</div>' +
            '<div class="dir"><div class="t">' + moeda(p.preco) + '</div><div class="s" data-inc="' + esc(p.controle) + '">+ incluir</div></div></div>';
        }).join('');
        marcarIncluidos();
        $('nProdutos').querySelectorAll('[data-oculto]').forEach(function (el) {
          el.addEventListener('click', function () {
            var p = j.produtos[parseInt(el.getAttribute('data-oculto'), 10)];
            toast(/^INATIVO/.test(p.oculto) ? 'Produto INATIVO: reative no cadastro (aba Estoque > Alterar cadastro) para vender.'
              : 'Produto cadastrado em ' + p.oculto.toLowerCase() + '. Corrija o campo Loja no Cadastro de Produtos.');
          });
        });
        $('nProdutos').querySelectorAll('.item[data-i]').forEach(function (el) {
          el.addEventListener('click', function () {
            var p = j.produtos[parseInt(el.getAttribute('data-i'), 10)];
            var ja = S.carrinho.filter(function (x) { return x.controle === p.controle; })[0];
            if (ja) ja.quantidade += 1; else S.carrinho.push({ controle: p.controle, descricao: p.descricao, unidade: p.unidade, preco: Number(p.preco),
              precoCadastro: Number(p.preco), quantidade: 1, ncmOk: p.ncmOk, codigoCliente: p.codigoCliente || '', equipamento: p.equipamento || null });
            if (!p.ncmOk) toast('Atencao: produto sem NCM valido. A nota so sai depois de corrigir o cadastro do produto.');
            else toast('Incluido: ' + p.descricao);
            desenharCarrinho();
          });
        });
      }).catch(function (e) { $('nProdutos').innerHTML = '<div class="aviso erro">' + esc(e.message) + '</div>'; });
    }

    // marca na lista da esquerda os produtos que ja estao na venda (e quantos)
    function marcarIncluidos() {
      document.querySelectorAll('#nProdutos [data-inc]').forEach(function (el) {
        var c = el.getAttribute('data-inc');
        var it = S.carrinho.filter(function (x) { return String(x.controle) === c; })[0];
        el.textContent = it ? 'na venda: ' + qtdTxt(it.quantidade) + ' (+1)' : '+ incluir';
        el.parentNode.parentNode.classList.toggle('naVenda', !!it);
      });
    }

    function desenharCarrinho() {
      var total = 0, qtdItens = S.carrinho.length;
      $('nCarrinho').innerHTML = '<h3 class="titItens">Itens da venda' + (qtdItens ? ' (' + qtdItens + ')' : '') + '</h3>' +
        (!qtdItens ? '<div class="vazio">Nenhum produto ainda.<br>Toque no produto ao lado para incluir.</div>' : S.carrinho.map(function (it, i) {
          var t = Math.round(it.preco * it.quantidade * 100) / 100; total += t;
          var mudou = it.precoCadastro !== undefined && Math.round(it.preco * 100) !== Math.round(it.precoCadastro * 100);
          return '<div class="etapa itemVenda"><div style="flex:1;min-width:0"><b>' + esc(it.descricao) + '</b>' +
            '<small style="display:flex;align-items:center;gap:4px;flex-wrap:wrap">' +
            (S.admin ? 'R$ <input data-pr="' + i + '" value="' + it.preco.toFixed(2).replace('.', ',') +
              '" inputmode="decimal" title="Valor unitario (toque para mudar)" style="width:86px;padding:4px 6px;margin:0' + (mudou ? ';border-color:var(--vermelho)' : '') + '">'
              : moeda(it.preco)) +
            ' / ' + esc(it.unidade) + ' = ' + moeda(t) + (it.ncmOk ? '' : ' - SEM NCM') + '</small>' +
            (mudou ? '<small style="color:var(--vermelho)">Valor alterado (cadastro ' + moeda(it.precoCadastro) + ')</small>' : '') +
            textoEquipamento(it.equipamento, false) +
            '<input data-cc="' + i + '" value="' + esc(it.codigoCliente || '') + '" maxlength="120" placeholder="Cod. do cliente na nota (opcional)"' +
            ' title="Sai na nota junto com o produto (ex.: CH05823_28)" style="padding:4px 6px;margin:4px 0 0">' +
            '</div><div class="qtd"><button data-m="' + i + '">-</button>' +
            '<input data-q="' + i + '" value="' + qtdTxt(it.quantidade) + '" inputmode="decimal"><button data-p="' + i + '">+</button></div></div>';
        }).join(''));
      $('nTotal').textContent = 'Total ' + moeda(total);
      $('nSubtotal').innerHTML = qtdItens ? 'Total <b>' + moeda(total) + '</b>' : '';
      marcarIncluidos();
      $('nCarrinho').querySelectorAll('[data-m]').forEach(function (b) { b.addEventListener('click', function () { mudar(+b.getAttribute('data-m'), -1); }); });
      $('nCarrinho').querySelectorAll('[data-p]').forEach(function (b) { b.addEventListener('click', function () { mudar(+b.getAttribute('data-p'), 1); }); });
      $('nCarrinho').querySelectorAll('[data-q]').forEach(function (inp) {
        inp.addEventListener('change', function () {
          var i = +inp.getAttribute('data-q'), v = parseFloat(inp.value.replace(',', '.'));
          if (!(v > 0)) S.carrinho.splice(i, 1); else S.carrinho[i].quantidade = v;
          desenharCarrinho();
        });
      });
      $('nCarrinho').querySelectorAll('[data-cc]').forEach(function (inp) {
        inp.addEventListener('input', function () { S.carrinho[+inp.getAttribute('data-cc')].codigoCliente = inp.value; });
      });
      $('nCarrinho').querySelectorAll('[data-pr]').forEach(function (inp) {
        inp.addEventListener('focus', function () { inp.select(); });
        inp.addEventListener('change', function () {
          var i = +inp.getAttribute('data-pr');
          var txt = inp.value.trim().replace(/\s|R\$/g, '');
          if (txt.indexOf(',') >= 0) txt = txt.replace(/\./g, '').replace(',', '.');
          var v = Math.round(parseFloat(txt) * 100) / 100;
          if (!(v > 0)) toast('Valor invalido: informe um valor maior que zero.');
          else S.carrinho[i].preco = v;
          desenharCarrinho();
        });
      });
    }
    function mudar(i, d) {
      var it = S.carrinho[i]; it.quantidade = Math.round((it.quantidade + d) * 1000) / 1000;
      if (it.quantidade <= 0) S.carrinho.splice(i, 1);
      desenharCarrinho();
    }

    function gravar() {
      if (!S.cliente) { toast('Escolha o cliente.'); return; }
      if (!S.carrinho.length) { toast('Inclua pelo menos um produto.'); return; }
      carregando(true, 'Gravando a pre-venda...');
      api('POST', '/api/vendas', {
        clienteId: S.cliente.id, formaPagamento: $('nForma').value, observacao: $('nObs').value.trim(),
        natureza: $('nNatureza') ? $('nNatureza').value : '',
        vencimento: $('nForma').value === 'CREDIARIO' ? $('nVenc').value : '',
        itens: S.carrinho.map(function (x) { return { controle: x.controle, quantidade: x.quantidade, preco: x.preco,
          codigoCliente: (x.codigoCliente || '').trim() }; })
      }).then(function (j) {
        carregando(false); toast(j.mensagem);
        S.carrinho = []; S.cliente = null; S.obs = ''; S.venc = '';
        ir('venda/' + j.venda.id);
      }).catch(falhou);
    }
  }

  // ------------------------------------------------------------------ VENDA (nota fiscal)
  function telaVenda(id) {
    titulo('Venda #' + id);
    if ($('tela').getAttribute('data-venda') !== String(id)) $('tela').innerHTML = '<div class="card vazio"><span class="spin"></span></div>';
    api('GET', '/api/vendas/' + id).then(function (j) { desenharVenda(j.venda); })
      .catch(function (e) { $('tela').innerHTML = '<div class="aviso erro">' + esc(e.message) + '</div>'; });
  }

  function desenharVenda(v) {
    var emAndamento = v.status === 'NA_FILA' || v.status === 'EMITINDO';
    var imp = v.impressao;
    var imprimindo = !!imp && (imp.status === 'NA_FILA' || imp.status === 'IMPRIMINDO');
    var val = v.validacao;
    var h = '<div class="card"><div style="display:flex;justify-content:space-between;gap:8px;align-items:center">' +
      '<div><div class="t" style="font-weight:700">' + esc(v.cliente) + '</div><div class="mini">' + esc(v.criado) + (S.admin && v.operador ? ' - vendedor ' + esc(v.operador) : '') + ' - ' + esc(v.formaPagamento) +
      (v.formaPagamento === 'CREDIARIO' ? ' (venc. ' + esc(v.vencimento ? v.vencimento.split('-').reverse().join('/') : 'no dia da nota') + ')' : '') +
      ' - ' + esc(v.terminal) + '</div>' + (v.natureza ? '<div class="mini">' + esc(v.natureza) + (v.cfop ? ' - CFOP ' + esc(v.cfop) : '') + '</div>' : '') +
      '</div><span class="tag ' + esc(v.status) + '">' + (emAndamento ? '<span class="spin"></span> ' : '') + esc(v.statusTexto) + '</span></div>' +
      '<div class="lista" style="margin-top:8px">' + (v.itens || []).map(function (it) {
        return '<div class="item" style="cursor:default"><div><div class="t">' + esc(it.descricao) + '</div><div class="s">' + qtdTxt(it.quantidade) + ' ' +
          esc(it.unidade) + ' x ' + moeda(it.unitario) + ' - NCM ' + esc(it.ncm || '?') + (it.ncmOk ? '' : ' (INVALIDO)') + '</div>' +
          (it.codigoCliente ? '<div class="s">Cod. do cliente na nota: <b>' + esc(it.codigoCliente) + '</b></div>' : '') + '</div><div class="dir">' + moeda(it.total) + '</div></div>';
      }).join('') + '</div><div class="total">' + moeda(v.total) + '</div></div>';

    if (v.status === 'NFE_CANCELADA') {
      // 1.24.2: nota emitida pelo app e cancelada depois no sistema - nao imprime nem envia; o DANFE sai com a marca de cancelada
      h += '<div class="card"><h2 style="color:var(--vermelho)">NF-e cancelada</h2><div class="aviso erro"><b>NF-e n&ordm; ' + esc(v.numero) +
        ' foi CANCELADA na SEFAZ.</b>\nEsta venda nao vale mais como nota fiscal.' + (v.mensagem ? '\n' + esc(v.mensagem) : '') + '</div>' +
        (S.admin ? '<label>Chave de acesso</label><div class="chave" id="vdChave">' + esc(v.chave) + '</div>' +
          '<button class="btn claro" id="vdCopiar">Copiar chave</button>' : '') +
        '<button class="btn claro" id="vdDanfe">Abrir DANFE (cancelada)</button>' +
        '<button class="btn verde" id="vdRefazer" style="margin-top:8px">Refazer pedido (mesmos itens)</button>' +
        '<p class="mini">Abre um pedido novo com o cliente e os itens desta nota. Troque o cliente, se precisar, e fature de novo.</p></div>';
    } else if (!S.admin) {
      // operador: so acompanha o pedido; quem fatura (emite a nota), imprime e envia e o administrador
      if (v.status === 'AUTORIZADA') {
        h += '<div class="card"><h2>Faturado</h2><div class="aviso bom"><b>NF-e n&ordm; ' + esc(v.numero) + ' emitida.</b></div>' +
          '<button class="btn" id="vdDanfe">Abrir DANFE (PDF)</button></div>';
      } else if (v.status === 'PRE_VENDA' || v.status === 'ERRO' || emAndamento) {
        h += '<div class="card"><div class="aviso atencao">' + (emAndamento ? '<span class="spin"></span> Faturando...' :
          'Pedido gravado. Aguardando o administrador faturar.') + '</div></div>';
      } else {
        h += '<div class="card"><div class="aviso atencao">' + esc(v.mensagem || v.statusTexto) + '</div></div>';
      }
    } else if (v.status === 'AUTORIZADA') {
      h += '<div class="card"><h2>NF-e autorizada</h2><div class="aviso bom"><b>NF-e n&ordm; ' + esc(v.numero) + ' emitida com sucesso.</b>' +
        (v.emailEnviado ? '\nEnviada por e-mail para ' + esc(v.emailEnviado) : '') + '</div>' +
        '<label>Chave de acesso</label><div class="chave" id="vdChave">' + esc(v.chave) + '</div>' +
        '<button class="btn claro" id="vdCopiar">Copiar chave</button>' +
        '<button class="btn" id="vdDanfe">Abrir DANFE (PDF)</button>' +
        (PAINEL ? '<label>Imprimir em (impressora padrao do computador da loja escolhida)</label>' +
          '<select id="vdLoja"><option value="' + LOJA_ATUAL + '">Nesta loja</option></select>'
          : '<label>Imprimir na loja (impressora padrao do computador da loja)</label>') +
        '<div style="display:flex;gap:8px;align-items:center"><span class="mini">Vias</span>' +
        '<input id="vdVias" type="number" inputmode="numeric" min="1" max="5" value="' + esc(String((imp && imp.vias) || 1)) + '" style="width:70px;flex:none">' +
        '<button class="btn" id="vdImprimir" style="flex:1"' + (imprimindo ? ' disabled' : '') + '>Imprimir na loja</button></div>' +
        (v.pedidoSistema ? '<label class="check"><input type="checkbox" id="vdOrdem"' + (lerGuardado('appvendas.ordemNota') === '0' ? '' : ' checked') +
          '> Com a Ordem de Entrega (pedido ' + esc(v.pedidoSistema) + ')</label>' + camposEntrega(v) +
          // 1.31.3: observacao que sai na Ordem de Entrega (vem a gravada ou a da nota; fica gravada)
          '<label>Observa&ccedil;&otilde;es (na Ordem de Entrega)</label><textarea id="vdObsOrdem" rows="3" maxlength="1000">' + esc(v.obsOrdem || '') + '</textarea>' +
          // 1.31.1: reimprimir so a Ordem de Entrega depois da nota emitida
          '<button class="btn claro" id="vdSoOrdem"' + (imprimindo ? ' disabled' : '') + '>Imprimir s&oacute; a Ordem de Entrega</button>' : '') +
        (imp ? '<div class="aviso ' + (imp.status === 'ERRO' ? 'erro' : imp.status === 'IMPRESSO' ? 'bom' : 'atencao') + '">' +
          (imprimindo ? '<span class="spin"></span> ' : '') + esc(imp.mensagem) + ' <span class="mini">(' + esc(imp.hora) + ')</span></div>' : '') +
        '<label>Enviar por e-mail para</label><input id="vdEmail" type="email" placeholder="e-mail do cliente">' +
        '<button class="btn verde" id="vdEnviar">' + (v.emailEnviado ? 'Enviar de novo' : 'Enviar por e-mail') + '</button>' +
        (v.mensagem && v.mensagem.indexOf('E-mail nao enviado') >= 0 ? '<div class="aviso atencao">' + esc(v.mensagem) + '</div>' : '') + '</div>';
    } else if (emAndamento) {
      h += '<div class="card"><div class="aviso atencao"><span class="spin"></span> ' + esc(v.mensagem || 'Emitindo...') +
        '\nPode sair desta tela: o agente continua emitindo.</div></div>';
    } else if (v.status === 'PRE_VENDA' || v.status === 'ERRO') {
      h += '<div class="card"><h2>Nota fiscal (NF-e)</h2>';
      if (v.status === 'ERRO') h += '<div class="aviso erro"><b>A nota nao foi emitida:</b>\n' + esc(v.mensagem) + '</div>';
      if (val) {
        (val.pendencias || []).forEach(function (p) { h += '<div class="aviso erro">' + esc(p) + '</div>'; });
        (val.avisos || []).forEach(function (p) { h += '<div class="aviso atencao">' + esc(p) + '</div>'; });
        if (val.podeEmitir) h += '<div class="aviso bom">Tudo validado: cliente, produtos (NCM) e certificado.</div>';
      }
      // 1.31.2: condicao de pagamento da nota (pode trocar antes de emitir / depois de uma rejeicao)
      var formas = (S.formas && S.formas.length ? S.formas : ['DINHEIRO', 'PIX', 'CARTAO DEBITO', 'CARTAO CREDITO', 'CREDIARIO']).slice();
      if (v.formaPagamento && formas.indexOf(v.formaPagamento) < 0) formas.unshift(v.formaPagamento);
      h += '<label>Forma de pagamento (condi&ccedil;&atilde;o da nota)</label><select id="vdForma">' +
        formas.map(function (f) { return '<option' + (f === v.formaPagamento ? ' selected' : '') + '>' + esc(f) + '</option>'; }).join('') + '</select>';
      if (v.formaPagamento === 'CREDIARIO') {
        // 1.30.0: vencimento do crediario que sai na nota (Fatura / Duplicatas); padrao = dia da emissao
        h += '<label>Vencimento do crediario (sai na nota)</label><input id="vdVenc" type="date" min="' + isoData(new Date()) +
          '" value="' + esc(v.vencimento && v.vencimento >= isoData(new Date()) ? v.vencimento : isoData(new Date())) + '">';
      }
      h += '<label class="check"><input type="checkbox" id="vdEnviarEmail"' + (S.enviarEmailPadrao ? ' checked' : '') + '> Enviar a nota por e-mail</label>' +
        '<label>E-mail (vazio = e-mail da ficha do cliente)</label><input id="vdEmailNota" type="email" placeholder="e-mail da ficha do cliente">' +
        // 1.23.0: imprimir na loja assim que a nota sair (nota + Ordem de Entrega / carregamento)
        '<label class="check"><input type="checkbox" id="vdImpLoja"' + (lerGuardado('appvendas.impLoja') === '0' ? '' : ' checked') +
        '> Imprimir na loja assim que a nota sair</label>' +
        '<div id="vdImpOpcoes" style="display:flex;gap:8px;align-items:center;flex-wrap:wrap"><span class="mini">Vias</span>' +
        '<input id="vdViasNota" type="number" inputmode="numeric" min="1" max="5" value="' + esc(lerGuardado('appvendas.viasNota') || '1') +
        '" style="width:70px;flex:none">' +
        '<label class="check" style="margin:0"><input type="checkbox" id="vdOrdemNota"' + (lerGuardado('appvendas.ordemNota') === '0' ? '' : ' checked') +
        '> Com a Ordem de Entrega (carregamento)</label></div>' + camposEntrega(v) +
        '<button class="btn verde" id="vdEmitir"' + (val && val.podeEmitir ? '' : ' disabled') + '>' + (v.status === 'ERRO' ? 'Tentar emitir de novo' : 'Emitir NF-e') + '</button>' +
        '<button class="btn claro" id="vdAtualizar">Validar de novo</button>' +
        (val && !val.podeEmitir ? '<button class="btn claro" id="vdFicha">Corrigir ficha do cliente</button>' : '') +
        '<button class="btn vermelho" id="vdCancelar">Cancelar pre-venda</button></div>';
    } else {
      h += '<div class="card"><div class="aviso atencao">' + esc(v.mensagem || v.statusTexto) + '</div></div>';
    }
    // 1.31.0: excluir o pedido (so administrador e so pedido sem nota fiscal)
    if (S.admin && !v.chave && !v.numero && ['PRE_VENDA', 'ERRO', 'CANCELADA', 'FINALIZADA_CAIXA'].indexOf(v.status) >= 0) {
      h += '<div class="card"><button class="btn vermelho" id="vdExcluir">Excluir pedido</button></div>';
    }
    $('tela').innerHTML = h;
    $('tela').setAttribute('data-venda', String(v.id));

    var on = function (id, fn) { if ($(id)) $(id).addEventListener('click', fn); };
    on('vdEmitir', function () {
      var enviar = $('vdEnviarEmail').checked;
      var email = $('vdEmailNota') ? $('vdEmailNota').value.trim() : '';
      if (enviar && email && !/^[^@\s,;]+@[^@\s,;]+\.[^@\s,;]+$/.test(email)) { toast('E-mail invalido: ' + email); return; }
      var imprimir = $('vdImpLoja').checked, vias = parseInt($('vdViasNota').value, 10), ordem = $('vdOrdemNota').checked;
      if (imprimir && !(vias >= 1 && vias <= 5)) { toast('Numero de vias: de 1 a 5.'); return; }
      guardar('appvendas.impLoja', imprimir ? '1' : '0');
      if (imprimir) { guardar('appvendas.viasNota', String(vias)); guardar('appvendas.ordemNota', ordem ? '1' : '0'); }
      carregando(true, 'Enviando para o agente emissor...');
      var pedido = { enviarEmail: enviar, email: email, vias: imprimir ? vias : 0, ordem: imprimir && ordem };
      if ($('vdVenc')) pedido.vencimento = $('vdVenc').value === isoData(new Date()) ? '' : $('vdVenc').value;
      if ($('vdEntrega')) { pedido.entrega = $('vdEntrega').value; pedido.retirada = $('vdRetirada').value; }
      api('POST', '/api/vendas/' + v.id + '/nota', pedido).then(function (j) {
        carregando(false);
        if (!j.ok) { toast(j.mensagem); if (j.validacao) { v.validacao = j.validacao; desenharVenda(v); } return; }
        toast(j.mensagem); desenharVenda(j.venda);
      }).catch(falhou);
    });
    if ($('vdImpLoja')) {
      var mostrarImp = function () { $('vdImpOpcoes').style.display = $('vdImpLoja').checked ? 'flex' : 'none'; };
      $('vdImpLoja').addEventListener('change', mostrarImp); mostrarImp();
    }
    on('vdAtualizar', function () { telaVenda(v.id); });
    on('vdFicha', function () { ir('cliente/' + v.clienteId); });
    on('vdCancelar', function () {
      confirmar('Cancelar esta pre-venda? O estoque sera devolvido.', 'Cancelar pre-venda', 'Voltar', true).then(function (r) {
        if (!r) return;
        carregando(true); api('POST', '/api/vendas/' + v.id + '/cancelar', {}).then(function (j) { carregando(false); toast(j.mensagem); desenharVenda(j.venda); }).catch(falhou);
      });
    });
    on('vdExcluir', function () {
      var aberta = v.status === 'PRE_VENDA' || v.status === 'ERRO';
      confirmar('Excluir o pedido #' + v.id + (v.cliente ? ' de ' + v.cliente : '') + '?' +
        (aberta ? ' A pre-venda sera cancelada e o estoque devolvido.' : '') + ' Nao da para desfazer.', 'Excluir', 'Voltar', true).then(function (r) {
        if (!r) return;
        carregando(true);
        api('POST', '/api/vendas/' + v.id + '/excluir', {}).then(function (j) {
          carregando(false); toast(j.mensagem); ir('vendas');
        }).catch(falhou);
      });
    });
    on('vdCopiar', function () {
      var t = v.chave;
      if (navigator.clipboard && window.isSecureContext) navigator.clipboard.writeText(t).then(function () { toast('Chave copiada.'); });
      else { var r = document.createRange(); r.selectNodeContents($('vdChave')); var s = getSelection(); s.removeAllRanges(); s.addRange(r);
        try { document.execCommand('copy'); toast('Chave copiada.'); } catch (e) { toast('Selecione e copie a chave.'); } }
    });
    on('vdDanfe', function () { window.open('api/vendas/' + v.id + '/danfe?t=' + encodeURIComponent(S.token), '_blank'); });
    // 1.29.1: nota cancelada -> pedido novo com o mesmo cliente e os mesmos itens (o cliente pode ser trocado antes de gravar)
    on('vdRefazer', function () {
      var itens = v.itens || [];
      if (!itens.length) { toast('Este pedido nao tem itens para copiar.'); return; }
      var seguir = S.carrinho && S.carrinho.length
        ? confirmar('Ja existe um pedido novo em digitacao. Trocar os itens dele pelos desta nota?', 'Trocar', 'Voltar')
        : Promise.resolve(true);
      seguir.then(function (ok) {
        if (!ok) return;
        carregando(true);
        api('GET', '/api/clientes/' + v.clienteId).then(function (j) { return j.cliente; }).catch(function () { return null; }).then(function (cli) {
          carregando(false);
          S.cliente = cli;
          S.carrinho = itens.map(function (it) {
            return { controle: it.controle, descricao: it.descricao, unidade: it.unidade, preco: Number(it.unitario),
              quantidade: Number(it.quantidade), ncmOk: it.ncmOk, codigoCliente: it.codigoCliente || '', equipamento: null };
          });
          if (v.formaPagamento && S.formas.indexOf(v.formaPagamento) >= 0) S.forma = v.formaPagamento;
          S.obs = ('Refeito do pedido #' + v.id + (v.numero ? ' (NF-e ' + v.numero + ' cancelada)' : '')).substring(0, 200);
          toast(cli ? 'Pedido copiado. Confira o cliente e grave.' : 'Itens copiados. Escolha o cliente e grave.');
          ir('nova');
        });
      });
    });
    on('vdImprimir', function () {
      var n = parseInt($('vdVias').value, 10);
      if (!(n >= 1 && n <= 5)) { toast('Numero de vias: de 1 a 5.'); return; }
      var loja = PAINEL && $('vdLoja') ? parseInt($('vdLoja').value, 10) : 0;
      var corpo = { vias: n };
      if (loja && loja !== LOJA_ATUAL) corpo.loja = loja;
      else if ($('vdOrdem')) {
        corpo.ordem = $('vdOrdem').checked; guardar('appvendas.ordemNota', corpo.ordem ? '1' : '0');
        if (corpo.ordem && $('vdEntrega')) { corpo.entrega = $('vdEntrega').value; corpo.retirada = $('vdRetirada').value; }
        if (corpo.ordem && $('vdObsOrdem')) corpo.observacao = $('vdObsOrdem').value.trim();
      }
      carregando(true, corpo.loja ? 'Enviando o DANFE para a impressora da outra loja...' : 'Enviando para a impressora da loja...');
      api('POST', '/api/vendas/' + v.id + '/imprimir', corpo).then(function (j) {
        carregando(false); toast(j.mensagem); telaVenda(v.id);
      }).catch(function (e) { carregando(false); toast(e.message); telaVenda(v.id); });
    });
    if ($('vdForma')) $('vdForma').addEventListener('change', function () {
      var f = $('vdForma').value;
      carregando(true, 'Trocando a forma de pagamento...');
      api('POST', '/api/vendas/' + v.id + '/forma', { formaPagamento: f }).then(function (j) {
        carregando(false); toast(j.mensagem); desenharVenda(j.venda);
      }).catch(function (e) { carregando(false); toast(e.message); telaVenda(v.id); });
    });
    on('vdSoOrdem', function () {
      var n = parseInt($('vdVias').value, 10);
      if (!(n >= 1 && n <= 5)) { toast('Numero de vias: de 1 a 5.'); return; }
      carregando(true, 'Enviando a Ordem de Entrega para a impressora da loja...');
      api('POST', '/api/vendas/' + v.id + '/imprimir', { vias: n, ordem: true, somenteOrdem: true,
        entrega: $('vdEntrega').value, retirada: $('vdRetirada').value,
        observacao: $('vdObsOrdem') ? $('vdObsOrdem').value.trim() : '' }).then(function (j) {
        carregando(false); toast(j.mensagem); telaVenda(v.id);
      }).catch(function (e) { carregando(false); toast(e.message); telaVenda(v.id); });
    });
    on('vdEnviar', function () {
      carregando(true, 'Enviando e-mail...');
      api('POST', '/api/vendas/' + v.id + '/email', { email: $('vdEmail').value.trim() }).then(function (j) {
        carregando(false); toast(j.mensagem); desenharVenda(j.venda);
      }).catch(falhou);
    });
    if ($('vdEmail') && !$('vdEmail').value) {
      api('GET', '/api/clientes/' + v.clienteId).then(function (j) { if ($('vdEmail') && !$('vdEmail').value) $('vdEmail').value = j.cliente.email || ''; }).catch(function () {});
    }
    if ($('vdEmailNota')) {
      api('GET', '/api/clientes/' + v.clienteId).then(function (j) {
        if ($('vdEmailNota')) $('vdEmailNota').placeholder = j.cliente.email ? 'ficha: ' + j.cliente.email : 'cliente sem e-mail na ficha: digite aqui';
      }).catch(function () {});
    }
    if (PAINEL && $('vdLoja')) {
      // lojas da empresa (o Painel responde este arquivo; nao vem da loja)
      fetch('painel-lojas.json', { credentials: 'same-origin' }).then(function (r) { return r.json(); }).then(function (j) {
        var sel = $('vdLoja'); if (!sel) return;
        var guard = lerGuardado('appvendas.lojaImpressao');
        sel.innerHTML = (j.lojas || []).map(function (l) {
          return '<option value="' + l.filial + '"' + (l.online ? '' : ' disabled') + '>' + esc(l.nome) +
            (l.filial === LOJA_ATUAL ? ' (esta loja)' : '') + (l.online ? '' : ' - desconectada') + '</option>';
        }).join('') || '<option value="' + LOJA_ATUAL + '">Nesta loja</option>';
        if (guard && sel.querySelector('option[value="' + guard + '"]:not([disabled])')) sel.value = guard; else sel.value = String(LOJA_ATUAL);
        sel.addEventListener('change', function () { guardar('appvendas.lojaImpressao', sel.value); });
      }).catch(function () {});
    }
    if (emAndamento || imprimindo) poll =setTimeout(function () { if (location.hash === '#venda/' + v.id) telaVenda(v.id); }, 2500);
  }

  // ------------------------------------------------------------------ inicio
  // 1.23.0: versao do sistema da loja no topo do app
  function mostrarVersao(v) { if (v && $('versao')) $('versao').textContent = 'v' + v; }
  api('GET', '/api/status').then(function (j) { mostrarVersao(j.versao); }).catch(function () {});
  if ('serviceWorker' in navigator && window.isSecureContext) {
    navigator.serviceWorker.register('sw.js').catch(function () {});
  }
  render();
})();
